package com.singboxtv.app.ui

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.work.WorkManager
import com.singboxtv.app.model.AppConfig
import com.singboxtv.app.network.RouteListLoader
import com.singboxtv.app.network.WarpClient
import com.singboxtv.app.service.RefreshListWorker
import com.singboxtv.app.service.SingBoxVpnService
import com.singboxtv.app.ui.nav.Routes
import com.singboxtv.app.ui.screen.LogScreen
import com.singboxtv.app.ui.theme.SingBoxTvTheme
import com.singboxtv.app.ui.theme.TvScreen
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val vpnPermissionLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                startServiceAndMarkRunning()
            } else {
                showMessage("Разрешение VPN не предоставлено — нельзя запустить туннель без root")
            }
        }

    // Локальное состояние экрана (синхронизируется при действиях пользователя).
    private var serviceRunning by mutableStateOf(false)
    private var listEntriesCount by mutableStateOf(0)
    private var listStatus by mutableStateOf("Список не загружен")
    private var warpRegistered by mutableStateOf(false)
    private var message by mutableStateOf<String?>(null)
    private var showExitConfirm by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Set up TV window flags for proper fullscreen display
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
        }
        window.setFlags(
            android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN or
            android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            android.view.WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR,
            android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN or
            android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            android.view.WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR
        )
        window.setBackgroundDrawableResource(android.R.color.black)
        window.decorView.setBackgroundColor(android.graphics.Color.parseColor("#0F172A"))
        AppConfig.initialize(this)

        // Load initial state from DataStore
        serviceRunning = AppConfig.isServiceRunning()
        warpRegistered = AppConfig.warpRegistered()
        
        // Автоматическая регистрация WARP при первом запуске (как wgcf).
        // Также перерегистрируем старые ключи без сохранённых локальных
        // адресов интерфейса (warp_address_v4 пуст до парсинга addresses).
        if (!warpRegistered || AppConfig.warpAddressV4.isEmpty()) {
            autoRegisterWarp()
        }
        
        // Обработка кнопки "Назад" на пульте для выхода из приложения
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (showExitConfirm) {
                    finish()
                } else {
                    showExitConfirm = true
                    showMessage("Нажмите «Назад» ещё раз для выхода")
                    // Сброс флага через 3 секунды
                    CoroutineScope(Dispatchers.Main + Job()).launch {
                        kotlinx.coroutines.delay(3000)
                        showExitConfirm = false
                    }
                }
            }
        })

        // Загружаем текущее состояние списка при запуске
        loadListStatus()

        setContent {
            SingBoxTvTheme {
                TvScreen {
                    val navController = rememberNavController()
                    NavHost(navController, startDestination = Routes.STATUS) {
                        composable(Routes.STATUS) {
                            MainScreen(
                                serviceRunning = serviceRunning,
                                listEntriesCount = listEntriesCount,
                                listStatus = listStatus,
                                warpRegistered = warpRegistered,
                                onStartVpn = ::startVpn,
                                onStopVpn = ::stopVpn,
                                onRegisterWarp = ::registerWarp,
                                onRefreshList = ::refreshList,
                                onNavigateSettings = { navController.navigate(Routes.SETTINGS) },
                                onNavigateLogs = { navController.navigate(Routes.LOGS) },
                                message = message,
                                onMessageDismiss = { message = null }
                            )
                        }
                        composable(Routes.SETTINGS) {
                            SettingsScreen(
                                listUrl = AppConfig.listUrl,
                                onListUrlChange = { AppConfig.listUrl = it },
                                updateIntervalMs = AppConfig.updateIntervalMs,
                                onIntervalChange = { AppConfig.updateIntervalMs = it },
                                warpRegistered = warpRegistered,
                                onRegisterWarp = ::registerWarp,
                                onSaveSettings = { url, intervalMs ->
                                    AppConfig.listUrl = url
                                    AppConfig.updateIntervalMs = intervalMs
                                    // Перезапускаем WorkManager с новым интервалом
                                    RefreshListWorker.schedulePeriodic(this@MainActivity, intervalMs / 60 / 1000)
                                    navController.popBackStack()
                                    showMessage("Настройки сохранены, VPN перезапускается...")
                                    if (serviceRunning) {
                                        restartVpn()
                                    }
                                },
                                onRestartVpn = ::restartVpn,
                                onNavigateBack = { navController.popBackStack() },
                                onViewListContent = ::viewListContent
                            )
                        }
                        composable(Routes.LOGS) {
                            LogScreen(
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }

    private fun showMessage(text: String) {
        message = text
    }

    // --- Автоматическая регистрация WARP (как wgcf) ---

    private fun autoRegisterWarp() {
        CoroutineScope(Dispatchers.Main + Job()).launch {
            try {
                val result = withContext(Dispatchers.IO) { WarpClient(this@MainActivity).register() }
                warpRegistered = true
                showMessage("WARP ключ автоматически зарегистрирован (лицензия: ${result.license})")
            } catch (e: Exception) {
                warpRegistered = false
                showMessage("Авто-регистрация WARP не удалась: ${e.message}. Нажмите «Зарег. WARP» для повторной попытки.")
            }
        }
    }

    // --- Управление службой / VPN ---

    private fun startVpn() {
        if (serviceRunning) return
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            // Требуется системное разрешение VPN — системный диалог.
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            startServiceAndMarkRunning()
        }
    }

    private fun startServiceAndMarkRunning() {
        serviceRunning = true
        // Сохраняем состояние в DataStore.
        CoroutineScope(Dispatchers.Main + Job()).launch {
            AppConfig.setServiceRunning(true)
        }
        val intent = Intent(this, SingBoxVpnService::class.java)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        // Планируем периодическое обновление списка
        val intervalMinutes = AppConfig.updateIntervalMs / 60 / 1000
        RefreshListWorker.schedulePeriodic(this, intervalMinutes)
        showMessage("Служба запущена, автообновление каждые $intervalMinutes мин")
    }

    private fun stopVpn() {
        if (!serviceRunning) return
        serviceRunning = false
        CoroutineScope(Dispatchers.Main + Job()).launch {
            AppConfig.setServiceRunning(false)
        }
        val intent = Intent(this, SingBoxVpnService::class.java)
        stopService(intent)
        // Отменяем периодическое обновление
        RefreshListWorker.cancel(this)
        showMessage("Служба остановлена")
    }

    private fun restartVpn() {
        stopVpn()
        CoroutineScope(Dispatchers.Main + Job()).launch {
            kotlinx.coroutines.delay(1000)
            startServiceAndMarkRunning()
        }
    }

    // --- WARP ---

    private fun registerWarp() {
        CoroutineScope(Dispatchers.Main + Job()).launch {
            try {
                val result = withContext(Dispatchers.IO) { WarpClient(this@MainActivity).register() }
                warpRegistered = true
                showMessage("WARP ключ зарегистрирован (лицензия: ${result.license})")
            } catch (e: Exception) {
                warpRegistered = false
                val msg = e.message ?: "неизвестная ошибка"
                // Специфичные сообщения для частых ошибок
                val friendlyMsg = when {
                    msg.contains("rate limit", ignoreCase = true) || msg.contains("too many", ignoreCase = true) ->
                        "Превышен лимит запросов. Подождите 5-10 минут и попробуйте снова."
                    msg.contains("network", ignoreCase = true) || msg.contains("connection", ignoreCase = true) ->
                        "Ошибка сети. Проверьте интернет и попробуйте снова."
                    msg.contains("timeout", ignoreCase = true) ->
                        "Таймаут соединения. Попробуйте снова."
                    else ->
                        "Ошибка: $msg. Проверьте интернет и попробуйте снова через минуту."
                }
                warpRegistered = false
                showMessage("Ошибка WARP: $friendlyMsg")
            }
        }
    }

    // --- Список адресов ---

    private fun refreshList() {
        val url = AppConfig.listUrl
        if (url.isEmpty()) {
            showMessage("Укажите ссылку на список в ⚙ Настройки")
            return
        }
        CoroutineScope(Dispatchers.Main + Job()).launch {
            try {
                val filesDir: File = applicationContext.filesDir
                val result = withContext(Dispatchers.IO) { RouteListLoader(this@MainActivity).load(url, filesDir) }
                listEntriesCount = result.entriesCount
                if (result.isEmpty) {
                    listStatus = "Список пуст — прямое соединение (это нормально)"
                    showMessage("Список пуст (это нормально). Прямое соединение.")
                } else {
                    listStatus = "Загружено ${result.entriesCount} адрес(ов) (доменов ${result.domains}, IP/CIDR ${result.ipCidrs})"
                    showMessage("Список обновлён: ${result.entriesCount} адрес(ов)")
                }
            } catch (e: Exception) {
                listStatus = "Ошибка загрузки списка"
                showMessage("Ошибка загрузки: ${e.message}")
            }
        }
    }

    private fun viewListContent() {
        val url = AppConfig.listUrl
        if (url.isEmpty()) {
            showMessage("Ссылка на список не задана. Задайте в ⚙ Настройки")
            return
        }
        CoroutineScope(Dispatchers.Main + Job()).launch {
            try {
                val filesDir: File = applicationContext.filesDir
                val result = withContext(Dispatchers.IO) { RouteListLoader(this@MainActivity).load(url, filesDir) }
                if (result.isEmpty) {
                    showMessage("Список пуст (это нормально). Прямое соединение.")
                } else {
                    val content = result.entries.joinToString("\n")
                    showMessage("Список (${result.entriesCount} адресов):\n$content")
                }
            } catch (e: Exception) {
                showMessage("Ошибка загрузки: ${e.message}")
            }
        }
    }

    private fun loadListStatus() {
        CoroutineScope(Dispatchers.IO + Job()).launch {
            val url = AppConfig.listUrl
            if (url.isNotEmpty()) {
                try {
                    val filesDir: File = applicationContext.filesDir
                    val result = withContext(Dispatchers.IO) { RouteListLoader(this@MainActivity).load(url, filesDir) }
                    withContext(Dispatchers.Main) {
                        listEntriesCount = result.entriesCount
                        if (result.isEmpty) {
                            listStatus = "Список пуст — прямое соединение (это нормально)"
                        } else {
                            listStatus = "Загружено ${result.entriesCount} адрес(ов) (доменов ${result.domains}, IP/CIDR ${result.ipCidrs})"
                        }
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        listStatus = "Ошибка загрузки: ${e.message}"
                    }
                }
            }
        }
    }

    private companion object {
        const val REQUEST_VPN_CODE = 1001
    }
}
