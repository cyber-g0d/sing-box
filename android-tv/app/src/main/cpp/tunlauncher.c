/*
 * Нативный лаунчер sing-box для SingBoxTV.
 *
 * Зачем нужен: Java ProcessBuilder на Android закрывает все унаследованные
 * файловые дескрипторы дочернего процесса, поэтому TUN-fd от VpnService
 * обычный fork через ProcessBuilder до sing-box не доносит (проверено на
 * устройстве: "SINGBOX_TUN_FD=146 is not a valid fd").
 *
 * Этот код форкает процесс напрямую: в ребёнке TUN-fd дублируется на номер 3
 * (с обязательным снятием FD_CLOEXEC), stdout/stderr перенаправляются в файл
 * лога, выставляется окружение SINGBOX_TUN_FD=3, и выполняется exec бинарника
 * sing-box из nativeLibraryDir. Родитель получает только PID и дальше
 * управляет процессом штатными средствами (kill/waitpid из Kotlin).
 */
#include <jni.h>
#include <fcntl.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <errno.h>
#include <signal.h>
#include <sys/wait.h>
#include <android/log.h>

static const char *TAG = "tunlauncher";

/* Номер, под которым ребёнок увидит TUN. */
#define CHILD_TUN_FD 3

JNIEXPORT jint JNICALL
Java_com_singboxtv_app_service_SingBoxRunner_nativeForkExec(
        JNIEnv *env, jobject thiz,
        jint tunFd, jstring binaryPath, jstring configPath,
        jstring logPath, jstring workDir) {
    (void) thiz;

    const char *bin = (*env)->GetStringUTFChars(env, binaryPath, NULL);
    const char *cfg = (*env)->GetStringUTFChars(env, configPath, NULL);
    const char *log = (*env)->GetStringUTFChars(env, logPath, NULL);
    const char *dir = (*env)->GetStringUTFChars(env, workDir, NULL);
    if (bin == NULL || cfg == NULL || log == NULL || dir == NULL) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "null argument string");
        return -1;
    }

    /* Лог открываем ДО fork: в ребёнке после fork можно вызывать только
       async-signal-safe функции, а open формально к ним не относится. */
    int logFd = open(log, O_WRONLY | O_CREAT | O_APPEND, 0644);
    if (logFd < 0) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "open log failed: errno=%d", errno);
        (*env)->ReleaseStringUTFChars(env, binaryPath, bin);
        (*env)->ReleaseStringUTFChars(env, configPath, cfg);
        (*env)->ReleaseStringUTFChars(env, logPath, log);
        (*env)->ReleaseStringUTFChars(env, workDir, dir);
        return -1;
    }

    /* Окружение ставим ДО fork (setenv тоже не async-signal-safe). */
    setenv("SINGBOX_TUN_FD", "3", 1);

    pid_t pid = fork();
    if (pid < 0) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "fork failed: errno=%d", errno);
        close(logFd);
        (*env)->ReleaseStringUTFChars(env, binaryPath, bin);
        (*env)->ReleaseStringUTFChars(env, configPath, cfg);
        (*env)->ReleaseStringUTFChars(env, logPath, log);
        (*env)->ReleaseStringUTFChars(env, workDir, dir);
        return -1;
    }

    if (pid == 0) {
        /* --- Ребёнок: только async-signal-safe вызовы до exec --- */
        if (chdir(dir) != 0) {
            /* best effort: sing-box получит абсолютные пути, chdir некритичен */
        }

        /* TUN-fd -> номер 3, обязательно без CLOEXEC, иначе exec его закроет. */
        if (tunFd != CHILD_TUN_FD) {
            dup2(tunFd, CHILD_TUN_FD);
        }
        fcntl(CHILD_TUN_FD, F_SETFD, 0);

        dup2(logFd, STDOUT_FILENO);
        dup2(logFd, STDERR_FILENO);
        if (logFd > STDERR_FILENO) {
            close(logFd);
        }

        execl(bin, bin, "run", "-c", cfg, (char *) NULL);
        dprintf(STDERR_FILENO, "tunlauncher: exec %s failed, errno=%d\n", bin, errno);
        _exit(127);
    }

    /* --- Родитель --- */
    close(logFd);
    (*env)->ReleaseStringUTFChars(env, binaryPath, bin);
    (*env)->ReleaseStringUTFChars(env, configPath, cfg);
    (*env)->ReleaseStringUTFChars(env, logPath, log);
    (*env)->ReleaseStringUTFChars(env, workDir, dir);
    return (jint) pid;
}

/*
 * Обёртки над waitpid/kill: в публичном Android SDK android.system.Os.waitpid
 * нет, а управлять порождённым через fork процессом как-то надо.
 *
 * nativeWaitStatus возвращает:
 *   >= 0 — сырой wstatus (декодируется в Kotlin)
 *   -1   — WNOHANG: ребёнок ещё жив, изменений нет
 *   -3   — EINTR, вызвать повторно
 *   -2   — прочая ошибка (ECHILD: уже дождались / нет такого ребёнка)
 */
JNIEXPORT jint JNICALL
Java_com_singboxtv_app_service_SingBoxRunner_nativeWaitStatus(
        JNIEnv *env, jobject thiz, jint pid, jint options) {
    (void) env;
    (void) thiz;
    int status = 0;
    pid_t r = waitpid((pid_t) pid, &status, (int) options);
    if (r == (pid_t) pid) {
        return (jint) status;
    }
    if (r == 0) {
        return -1;
    }
    if (errno == EINTR) {
        return -3;
    }
    return -2;
}

/* nativeKill: 0 при успехе, иначе errno. */
JNIEXPORT jint JNICALL
Java_com_singboxtv_app_service_SingBoxRunner_nativeKill(
        JNIEnv *env, jobject thiz, jint pid, jint sig) {
    (void) env;
    (void) thiz;
    if (kill((pid_t) pid, (int) sig) == 0) {
        return 0;
    }
    return (jint) errno;
}
