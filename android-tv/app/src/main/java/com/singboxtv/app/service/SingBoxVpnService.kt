package com.singboxtv.app.service

import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.VpnService
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import androidx.core.content.ContextCompat
import com.singboxtv.app.model.AppConfig
import com.singboxtv.app.model.SingBoxConfig
import com.singboxtv.app.network.RouteListLoader
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * VpnService — создаёт локальный TUN-интерфейс без root. Весь трафик приставки
 * (кроме трафика самого приложения) попадает в sing-box, который маршрутизирует
 * его по правилам (WARP для адресов из списка / direct для всего остального).
 *
 * Fail-open: если sing-box не может стартовать или завершается, TUN закрывается,
 * и трафик снова идёт напрямую — приставка никогда не остаётся без интернета
 * из-за упавшего VPN.
 *
 * Жизненный цикл:
 *   1. MainActivity запрашивает разрешение VPN (VpnService.prepare -> системный диалог).
 *   2. После разрешения запускается этот сервис (foreground).
 *   3. establish() возвращает ParcelFileDescriptor TUN, который передаётся в SingBoxRunner.
 *   4. При остановке — закрываем TUN и завершаем процесс sing-box.
 */
class SingBoxVpnService : VpnService() {

    private val runner = SingBoxRunner(this)
    @Volatile private var vpnFd: ParcelFileDescriptor? = null
    @Volatile private var stopping = false
    private val generation = AtomicInteger(0)
    private val restartReceiver = RestartReceiver()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // Регистрируем broadcast receiver для перезапуска конфига
        val filter = IntentFilter("com.singboxtv.app.RESTART_VPN")
        ContextCompat.registerReceiver(
            this,
            restartReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val filesDir = applicationContext.filesDir

        // Если не включён — ничего не делаем (включение идёт из MainActivity).
        if (!AppConfig.isServiceRunning()) {
            stopSelf(startId)
            return Service.START_NOT_STICKY
        }

        // Подготовка VPN: если система не выдала разрешение — просим пользователя.
        val prepareIntent = VpnService.prepare(applicationContext)
        if (prepareIntent != null) {
            // Нужно системное разрешение — запускаем активность с запросом.
            val pending = PendingIntent.getActivity(
                applicationContext, 0, prepareIntent,
                PendingIntent.FLAG_IMMUTABLE
            )
            try {
                pending.send()
            } catch (e: Exception) {
                // ignore
            }
            stopSelf(startId)
            return Service.START_NOT_STICKY
        }

        startForeground(1, NotificationHelper.channelNotification(this, "SingBox TV", "VPN-туннель активен"))

        // Загружаем/перезагружаем список адресов перед стартом.
        reloadRulesetAndStart(filesDir)

        return Service.START_STICKY
    }

    /**
     * Запуск/перезапуск в фоновом потоке: загрузка списка по сети, извлечение
     * бинарника (64 МБ) и `sing-box check` блокировали бы главный поток сервиса
     * и приводили к ANR с убийством приложения.
     */
    private fun reloadRulesetAndStart(filesDir: File) {
        thread(isDaemon = true, name = "singbox-start") {
            try {
                reloadRulesetAndStartInternal(filesDir)
            } catch (e: Exception) {
                runner.appendLog(filesDir, "[SingBoxTV] ошибка запуска: ${e.message}")
                failOpen(filesDir, generation.get(), "исключение при запуске: ${e.message}")
            }
        }
    }

    private fun reloadRulesetAndStartInternal(filesDir: File) {
        val gen = generation.incrementAndGet()
        stopping = false

        // (Опционально) перезагружаем список адресов перед стартом, если задан URL.
        // Пустой список — норма: маршрутизация будет прямой, WARP не используется.
        val listUrl = AppConfig.listUrl
        var rulesetPath = SingBoxConfig.rulesetPath(filesDir)
        var rulesetNonEmpty = false
        if (listUrl.isNotEmpty()) {
            try {
                val result = RouteListLoader(applicationContext).load(listUrl, filesDir)
                rulesetPath = result.path
                rulesetNonEmpty = result.entriesCount > 0
            } catch (e: Exception) {
                // Если список не загрузился — оставляем предыдущий/пустой, маршрутизация прямая.
                RouteListLoader(applicationContext).writeEmptyRuleset(filesDir)
                rulesetNonEmpty = false
            }
        } else {
            RouteListLoader(applicationContext).writeEmptyRuleset(filesDir)
        }

        // Лог каждого запуска начинаем с чистого листа (дальше — только append).
        runner.truncateLog(filesDir)

        // Пишем конфигурацию sing-box.
        runner.writeConfig(filesDir, rulesetPath, rulesetNonEmpty)

        // Fail-open: проверяем конфиг ДО установки TUN. Битый конфиг не должен
        // превращать интерфейс в чёрную дыру — лучше остаться на прямом соединении.
        val (checkOk, checkOutput) = runner.checkConfig(filesDir)
        runner.appendLog(
            filesDir,
            "[SingBoxTV] sing-box check (gen=$gen, правил в списке: ${if (rulesetNonEmpty) ">0" else 0}): " +
                if (checkOk) "OK" else "FAILED: $checkOutput"
        )
        if (!checkOk) {
            failOpen(filesDir, gen, "конфиг sing-box не прошёл проверку")
            return
        }

        // Закрываем предыдущий TUN (перезапуск по broadcast).
        vpnFd?.close()
        vpnFd = null

        // Устанавливаем VPN-туннель: весь трафик, кроме нашего приложения (сокеты sing-box
        // и служебные запросы идут напрямую, минуя TUN — иначе зацикливание).
        val builder = Builder()
        builder.setSession("SingBoxTV")
        builder.setMtu(1500)
        try {
            builder.addDisallowedApplication(packageName)
        } catch (e: Exception) {
            // ignore: пакет приложения всегда доступен в этом процессе
        }
        builder.addAddress("172.19.0.1", 30) // /30 -> маска 255.255.255.252
        builder.addAddress("fd00::1", 126)
        builder.addRoute("0.0.0.0", 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.addRoute("::", 0)
        }
        vpnFd = builder.establish()

        if (vpnFd == null) {
            failOpen(filesDir, gen, "VpnService.establish() вернул null")
            return
        }

        // Запускаем sing-box с этим TUN-файловым дескриптором.
        val proc = try {
            runner.start(filesDir, vpnFd!!)
        } catch (e: Exception) {
            failOpen(filesDir, gen, "не удалось запустить sing-box: ${e.message}")
            return
        }

        runner.appendLog(filesDir, "[SingBoxTV] sing-box запущен (gen=$gen)")

        // Сторожевой поток: если sing-box завершится сам, закрываем TUN,
        // чтобы трафик не остался в мёртвом туннеле (fail-open).
        thread(isDaemon = true, name = "singbox-watch") {
            val exitCode = try {
                proc.waitForExit()
            } catch (_: Exception) {
                -1
            }
            if (!stopping && generation.get() == gen && AppConfig.isServiceRunning()) {
                runner.appendLog(
                    filesDir,
                    "[SingBoxTV] sing-box завершился (код $exitCode), закрываем TUN — трафик пойдёт напрямую"
                )
                failOpen(filesDir, gen, "sing-box завершился с кодом $exitCode")
            }
        }
    }

    /** Закрывает TUN и останавливает сервис: трафик возвращается на прямое соединение. */
    private fun failOpen(filesDir: File, gen: Int, reason: String) {
        if (generation.get() != gen) return
        runner.appendLog(filesDir, "[SingBoxTV] fail-open (gen=$gen): $reason")
        try {
            vpnFd?.close()
        } catch (_: Exception) {
            // ignore
        }
        vpnFd = null
        CoroutineScope(Dispatchers.IO).launch {
            AppConfig.setServiceRunning(false)
        }
        stopSelf()
    }

    private inner class RestartReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val filesDir = applicationContext.filesDir
            reloadRulesetAndStart(filesDir)
        }
    }

    override fun onDestroy() {
        stopping = true
        generation.incrementAndGet() // инвалидируем сторожевые потоки
        try {
            unregisterReceiver(restartReceiver)
        } catch (e: Exception) {
            // ignore
        }
        runner.stop()
        vpnFd?.close()
        vpnFd = null
        stopForeground(true)
        super.onDestroy()
    }
}
