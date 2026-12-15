package com.singboxtv.app.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.singboxtv.app.model.AppConfig
import com.singboxtv.app.model.SingBoxConfig
import com.singboxtv.app.network.RouteListLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Worker для периодического обновления списка адресов.
 * Запускается через WorkManager когда VPN служба активна.
 */
class RefreshListWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        // Проверяем, что служба должна быть запущена
        val serviceRunning = AppConfig.isServiceRunning()
        if (!serviceRunning) {
            return@withContext Result.success() // Служба не активна — ничего не делаем
        }

        val listUrl = AppConfig.listUrl
        if (listUrl.isEmpty()) {
            return@withContext Result.success() // URL не задан — пропускаем
        }

        val filesDir = applicationContext.filesDir

        return@withContext try {
            val result = RouteListLoader(applicationContext).load(listUrl, filesDir)
            
            // Перезаписываем конфиг и перезапускаем sing-box при любом успешном
            // обновлении списка — в том числе когда список стал пустым
            // (конфиг без WARP-endpoint = всё напрямую).
            run {
                val rulesetPath = result.path
                val rulesetNonEmpty = result.entriesCount > 0

                // Обновляем конфигурацию sing-box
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
                
                // Сигнализируем sing-box о перезагрузке конфига (через SIGHUP или перезапуск процесса)
                // Для простоты — перезапускаем службу
                scheduleServiceRestart()
            }
            
            Result.success()
        } catch (e: Exception) {
            // Логируем ошибку, но не падаем — WorkManager попробует снова по расписанию
            android.util.Log.e("RefreshListWorker", "Failed to refresh list", e)
            Result.retry()
        }
    }

    private fun scheduleServiceRestart() {
        // Отправляем broadcast для перезапуска VPN службы
        val intent = android.content.Intent("com.singboxtv.app.RESTART_VPN")
        applicationContext.sendBroadcast(intent)
    }

    companion object {
        const val WORK_NAME = "refresh_list_work"
        
        fun schedulePeriodic(context: Context, intervalMinutes: Long) {
            val workManager = androidx.work.WorkManager.getInstance(context)
            val existingWork = workManager.getWorkInfosForUniqueWorkLiveData(WORK_NAME)
            
            val constraints = androidx.work.Constraints.Builder()
                .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
                .build()

            val request = androidx.work.PeriodicWorkRequestBuilder<RefreshListWorker>(
                java.lang.Math.max(intervalMinutes, 15), // Минимум 15 минут
                java.util.concurrent.TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .build()

            workManager.enqueueUniquePeriodicWork(
                WORK_NAME,
                androidx.work.ExistingPeriodicWorkPolicy.REPLACE,
                request
            )
        }

        fun cancel(context: Context) {
            val workManager = androidx.work.WorkManager.getInstance(context)
            workManager.cancelUniqueWork(WORK_NAME)
        }
    }
}