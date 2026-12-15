package com.singboxtv.app.service

import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import com.singboxtv.app.model.AppConfig
import com.singboxtv.app.model.SingBoxConfig
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Запускает бинарник sing-box как дочерний процесс.
 *
 * Архитектура без root:
 *   1. VpnService (SingBoxVpnService) создаёт локальный TUN-интерфейс и маршруты к нему.
 *   2. SingBoxRunner запускает sing-box с конфигурацией, где inbound типа "tun"
 *      читает пакеты из готового TUN и маршрутизирует их (WARP / direct).
 *   3. Трафик самого приложения (сокеты sing-box) исключён из TUN через
 *      VpnService.Builder.addDisallowedApplication — зацикливания нет.
 *
 * Туннель без root — две обязательные договорённости:
 *  a) Штатный sing-box сам создаёт TUN через /dev/tun + netlink, что без root
 *     невозможно. В protocol/tun/inbound.go добавлен патч: если задана переменная
 *     окружения SINGBOX_TUN_FD, sing-box оборачивает готовый fd от VpnService
 *     (sing-tun Options.FileDescriptor) и не трогает маршруты.
 *  b) Java ProcessBuilder на Android закрывает унаследованные fd дочернего
 *     процесса, поэтому fd до sing-box доставляет нативный лаунчер из
 *     libtunlauncher.so (cpp/tunlauncher.c): fork + dup2(fd,3) без CLOEXEC + exec.
 *     ProcessBuilder остался только для `sing-box check` (fd там не нужен).
 *
 * Бинарник sing-box лежит в jniLibs как libsingbox.so и исполняется из
 * nativeLibraryDir: SELinux запрещает запуск исполняемых файлов из files/
 * для приложений с targetSdk 35 (execute_no_trans на app_data_file).
 */
class SingBoxRunner(private val context: Context) {

    /** Дескриптор запущенного дочернего процесса (нативный PID или Process). */
    abstract class StartHandle {
        /** Блокирующе ждёт завершения, возвращает exit code (или -signal). */
        abstract fun waitForExit(): Int
        abstract fun isAlive(): Boolean
        /** SIGTERM/process.destroy, через таймаут — жёсткое завершение. */
        abstract fun destroy()
    }

    private class ProcessHandle(private val proc: Process) : StartHandle() {
        override fun waitForExit(): Int = try {
            proc.waitFor()
        } catch (_: Exception) {
            -1
        }

        override fun isAlive(): Boolean =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                proc.isAlive
            } else {
                try {
                    proc.exitValue()
                    false
                } catch (_: IllegalThreadStateException) {
                    true
                }
            }

        override fun destroy() {
            try {
                proc.destroy()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    if (!proc.waitFor(5, TimeUnit.SECONDS)) {
                        proc.destroyForcibly()
                    }
                } else {
                    val deadline = System.currentTimeMillis() + 5_000L
                    while (System.currentTimeMillis() < deadline) {
                        try {
                            proc.exitValue()
                            break
                        } catch (_: IllegalThreadStateException) {
                            Thread.sleep(100)
                        }
                    }
                }
            } catch (_: Exception) {
                // ignore
            }
        }
    }

    private class PidHandle(private val pid: Int) : StartHandle() {
        @Volatile private var exited = false
        @Volatile private var exitCode = -1

        override fun waitForExit(): Int {
            if (exited) return exitCode
            while (true) {
                // nativeWaitStatus: >=0 сырой статус; -1 ещё жив (WNOHANG);
                // -3 EINTR (повторить); -2 ECHILD (уже дождались в другом потоке).
                when (val r = SingBoxRunner.nativeWaitStatus(pid, 0)) {
                    -3 -> continue
                    -2 -> {
                        exited = true
                        return exitCode
                    }
                    -1 -> continue // blocking wait не должен возвращать -1, но подстрахуемся
                    else -> {
                        exited = true
                        exitCode = decodeStatus(r)
                        return exitCode
                    }
                }
            }
        }

        override fun isAlive(): Boolean {
            if (exited) return false
            return when (val r = SingBoxRunner.nativeWaitStatus(pid, WNOHANG)) {
                -1 -> true  // изменений нет — жив
                -3 -> true  // EINTR — считаем живым, перепроверит вызывающий
                -2 -> {
                    exited = true
                    false
                }
                else -> {
                    exited = true
                    exitCode = decodeStatus(r)
                    false
                }
            }
        }

        override fun destroy() {
            if (exited) return
            if (SingBoxRunner.nativeKill(pid, 15) != 0) return // SIGTERM: sing-box закроет стек штатно
            val deadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline) {
                if (!isAlive()) return
                try {
                    Thread.sleep(100)
                } catch (_: InterruptedException) {
                    break
                }
            }
            if (isAlive()) {
                SingBoxRunner.nativeKill(pid, 9) // SIGKILL
                waitForExit()
            }
        }

        private fun decodeStatus(status: Int): Int {
            val signal = status and 0x7f
            return when {
                signal == 0 -> (status shr 8) and 0xff // WIFEXITED -> WEXITSTATUS
                signal in 1..64 -> -signal            // WIFSIGNALED -> -WTERMSIG
                else -> status
            }
        }

        private companion object {
            const val WNOHANG = 1
        }
    }

    companion object {
        private const val LOG_FILE_NAME = "singbox.log"

        // Имя бинарника в jniLibs (исполняется из nativeLibraryDir; запуск из files/
        // запрещён политикой SELinux execute_no_trans для targetSdk 35).
        private const val LIB_BINARY_NAME = "libsingbox.so"

        /**
         * Версия fallback-копии бинарника в files/ (assets). Основной путь —
        * jniLibs/nativeLibraryDir, его обновляет установщик APK.
         */
        private const val BINARY_VERSION = "2026-12-15-tunfd1"

        @Volatile private var nativeLoadAttempted = false
        @Volatile private var nativeAvailable = false

        /**
         * Форкает sing-box: ребёнок получает TUN-fd на номере 3 (без CLOEXEC),
         * stdout/stderr -> logPath, окружение SINGBOX_TUN_FD=3.
         * Возвращает PID ребёнка или -1 при ошибке.
         */
        @JvmStatic
        external fun nativeForkExec(
            tunFd: Int,
            binaryPath: String,
            configPath: String,
            logPath: String,
            workDir: String
        ): Int

        /**
         * waitpid из libtunlauncher (в публичном Android SDK Os.waitpid нет).
         * Возвращает сырой wstatus >= 0; -1 если WNOHANG и ребёнок жив;
         * -3 при EINTR (повторить); -2 при ECHILD/ошибке.
         */
        @JvmStatic
        external fun nativeWaitStatus(pid: Int, options: Int): Int

        /** kill(pid, sig) из libtunlauncher: 0 при успехе, иначе errno. */
        @JvmStatic
        external fun nativeKill(pid: Int, sig: Int): Int

        fun isNativeAvailable(): Boolean {
            if (!nativeLoadAttempted) {
                synchronized(SingBoxRunner::class.java) {
                    if (!nativeLoadAttempted) {
                        nativeAvailable = try {
                            System.loadLibrary("tunlauncher")
                            true
                        } catch (_: Throwable) {
                            false
                        }
                        nativeLoadAttempted = true
                    }
                }
            }
            return nativeAvailable
        }
    }

    private fun assetBinaryName(): String =
        if (Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a") "singbox_arm64" else "singbox"

    @Volatile private var handle: StartHandle? = null
    @Volatile private var vpnFd: ParcelFileDescriptor? = null

    fun isRunning(): Boolean = handle?.isAlive() == true

    /**
     * Основной путь бинарника: файл из nativeLibraryDir (jniLibs/libsingbox.so,
     * распаковывается установщиком APK). Запуск из files/ запрещён SELinux
     * (execute_no_trans для app_data_file при targetSdk 35) — поэтому assets-копия
     * осталась только как fallback для старых установок.
     */
    fun binaryFile(filesDir: File): File {
        val lib = File(context.applicationInfo.nativeLibraryDir, LIB_BINARY_NAME)
        if (lib.exists()) return lib
        return ensureBinary(filesDir)
    }

    /**
     * Fallback: извлекает бинарник sing-box из assets в внутреннюю директорию.
     * (Исполнение оттуда на targetSdk 35 заблокировано SELinux, но файл может
     * пригодиться для диагностики командой check через run-as.)
     */
    fun ensureBinary(filesDir: File): File {
        val binary = File(filesDir, AppConfig.SINGBOX_BINARY_NAME)
        if (binary.exists() && binary.length() > 0 &&
            AppConfig.singboxBinaryVersion == BINARY_VERSION
        ) {
            return binary
        }

        val tmp = File(filesDir, AppConfig.SINGBOX_BINARY_NAME + ".tmp")
        context.assets.open(assetBinaryName()).use { input ->
            tmp.outputStream().use { output ->
                input.copyTo(output)
            }
        }
        tmp.setReadable(true, false)
        tmp.setExecutable(true, false)
        tmp.setWritable(true, false)
        if (!tmp.renameTo(binary)) {
            tmp.copyTo(binary, overwrite = true)
            tmp.delete()
        }
        AppConfig.singboxBinaryVersion = BINARY_VERSION
        return binary
    }

    /**
     * Сериализует конфигурацию sing-box в JSON и пишет в filesDir/config.json.
     */
    fun writeConfig(
        filesDir: File,
        rulesetPath: String,
        rulesetNonEmpty: Boolean
    ): File {
        val config = SingBoxConfig.build(
            filesDir = filesDir,
            warpPrivateKey = AppConfig.warpPrivateKey,
            warpServerPublicKey = AppConfig.warpServerPublicKey,
            warpServerEndpoint = AppConfig.warpServerEndpoint,
            warpServerPort = AppConfig.warpServerPort.toInt(),
            rulesetPath = rulesetPath,
            rulesetNonEmpty = rulesetNonEmpty,
            warpAddressV4 = AppConfig.warpAddressV4,
            warpAddressV6 = AppConfig.warpAddressV6
        )
        val json = com.singboxtv.app.network.JsonUtils.toJsonPretty(config)
        val configFile = File(filesDir, AppConfig.CONFIG_FILE_NAME)
        configFile.writeText(json)
        return configFile
    }

    /**
     * Запускает sing-box с переданным TUN-файловым дескриптором от VpnService.
     * Основной путь — нативный форк (libtunlauncher): только он доставляет fd
     * ребёнку. ProcessBuilder оставлен как запасной вариант (его TUN-fd, скорее
     * всего, будет закрыт — sing-box тогда завершится, и сервис сделает fail-open).
     */
    fun start(filesDir: File, tunFd: ParcelFileDescriptor): StartHandle {
        stop() // на всякий случай завершаем старый процесс

        val binary = binaryFile(filesDir)
        val configFile = File(filesDir, AppConfig.CONFIG_FILE_NAME)
        if (!configFile.exists()) {
            throw IllegalStateException("Конфигурация sing-box не записана. Вызовите writeConfig перед start.")
        }
        val logFile = File(filesDir, LOG_FILE_NAME)

        val newHandle: StartHandle = if (isNativeAvailable()) {
            startNative(binary, configFile, logFile, filesDir, tunFd)
        } else {
            startViaProcessBuilder(binary, configFile, logFile, filesDir, tunFd)
        }
        handle = newHandle
        vpnFd = tunFd
        return newHandle
    }

    private fun startNative(
        binary: File,
        configFile: File,
        logFile: File,
        filesDir: File,
        tunFd: ParcelFileDescriptor
    ): StartHandle {
        // detachFd: fd остаётся открытым в нашем процессе; ребёнок получит копию
        // на номере 3 в момент fork (см. cpp/tunlauncher.c).
        val fd = tunFd.detachFd()
        val pid = nativeForkExec(
            /* tunFd = */ fd,
            /* binaryPath = */ binary.absolutePath,
            /* configPath = */ configFile.absolutePath,
            /* logPath = */ logFile.absolutePath,
            /* workDir = */ filesDir.absolutePath
        )
        if (pid <= 0) {
            throw IllegalStateException("nativeForkExec вернул $pid")
        }
        return PidHandle(pid)
    }

    private fun startViaProcessBuilder(
        binary: File,
        configFile: File,
        logFile: File,
        filesDir: File,
        tunFd: ParcelFileDescriptor
    ): StartHandle {
        val pb = ProcessBuilder(
            binary.absolutePath,
            "run",
            "-c",
            configFile.absolutePath
        )
        pb.directory(filesDir)
        pb.redirectErrorStream(true)
        pb.environment()["SINGBOX_TUN_FD"] = tunFd.detachFd().toString()

        val proc = pb.start()

        // Читаем stdout/stderr sing-box в фоновом потоке и дописываем в файл лога,
        // чтобы процесс не заблокировался на заполнении pipe.
        thread(isDaemon = true, name = "singbox-log-reader") {
            try {
                proc.inputStream.use { input ->
                    java.io.FileOutputStream(logFile, true).use { out ->
                        input.copyTo(out)
                    }
                }
            } catch (_: Exception) {
                // ignore
            }
        }

        return ProcessHandle(proc)
    }

    fun stop() {
        val h = handle
        handle = null
        h?.destroy()
        // vpnFd после detachFd() нам больше не принадлежит (fd живёт в ребёнке
        // и в нашем процессе как сырой номер) — ParcelFileDescriptor не закрываем.
        vpnFd = null
    }

    fun readLog(filesDir: File): String {
        val logFile = File(filesDir, LOG_FILE_NAME)
        return if (logFile.exists()) logFile.readText() else ""
    }

    /** Дописывает строку в файл лога sing-box (диагностика запуска из Kotlin). */
    fun appendLog(filesDir: File, text: String) {
        try {
            java.io.FileOutputStream(File(filesDir, LOG_FILE_NAME), true).use { out ->
                out.write((text.trimEnd() + "\n").toByteArray())
            }
        } catch (_: Exception) {
            // ignore
        }
    }

    /** Очищает файл лога. Вызывается перед проверкой конфига нового запуска. */
    fun truncateLog(filesDir: File) {
        try {
            File(filesDir, LOG_FILE_NAME).writeText("")
        } catch (_: Exception) {
            // ignore
        }
    }

    /**
     * Проверяет конфиг командой `sing-box check` ДО того, как VpnService
     * установит TUN. Fail-open: битый конфиг не должен превращать TUN
     * в чёрную дыру для всего трафика приставки.
     */
    fun checkConfig(filesDir: File): Pair<Boolean, String> {
        val binary = binaryFile(filesDir)
        val configFile = File(filesDir, AppConfig.CONFIG_FILE_NAME)
        if (!configFile.exists()) {
            return false to "config.json не найден"
        }
        val pb = ProcessBuilder(binary.absolutePath, "check", "-c", configFile.absolutePath)
        pb.directory(filesDir)
        pb.redirectErrorStream(true)
        return try {
            val proc = pb.start()
            val output = proc.inputStream.readBytes().toString(Charsets.UTF_8)
            val finished = proc.waitFor(30, TimeUnit.SECONDS)
            if (!finished) proc.destroy()
            val ok = finished && proc.exitValueSafe() == 0
            ok to output.trim()
        } catch (e: Exception) {
            false to (e.message ?: e.toString())
        }
    }

    private fun Process.exitValueSafe(): Int = try {
        exitValue()
    } catch (_: Exception) {
        -1
    }
}
