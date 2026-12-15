package com.singboxtv.app.ui.nav

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.singboxtv.app.ui.MainScreen
import com.singboxtv.app.ui.SettingsScreen
import com.singboxtv.app.ui.screen.LogScreen
import com.singboxtv.app.ui.theme.SingBoxTvTheme
import com.singboxtv.app.ui.theme.TvScreen

object Routes {
    const val STATUS = "status"
    const val SETTINGS = "settings"
    const val LOGS = "logs"
}

@Composable
fun SingBoxNavHost(
    serviceRunning: Boolean,
    listEntriesCount: Int,
    listStatus: String,
    warpRegistered: Boolean,
    onStartVpn: () -> Unit,
    onStopVpn: () -> Unit,
    onRegisterWarp: () -> Unit,
    onRefreshList: () -> Unit,
    onNavigateSettings: () -> Unit,
    onNavigateLogs: () -> Unit,
    message: String?,
    onMessageDismiss: () -> Unit,
    onSaveSettings: (String, Long) -> Unit,
    onRestartVpn: () -> Unit,
    onViewListContent: () -> Unit
) {
    val navController = rememberNavController()
    SingBoxTvTheme {
        TvScreen {
            NavHost(navController, startDestination = Routes.STATUS) {
                composable(Routes.STATUS) {
                    MainScreen(
                        serviceRunning = serviceRunning,
                        listEntriesCount = listEntriesCount,
                        listStatus = listStatus,
                        warpRegistered = warpRegistered,
                        onStartVpn = onStartVpn,
                        onStopVpn = onStopVpn,
                        onRegisterWarp = onRegisterWarp,
                        onRefreshList = onRefreshList,
                        onNavigateSettings = onNavigateSettings,
                        onNavigateLogs = onNavigateLogs,
                        message = message,
                        onMessageDismiss = onMessageDismiss
                    )
                }
                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        listUrl = "",
                        onListUrlChange = {},
                        updateIntervalMs = 0,
                        onIntervalChange = {},
                        warpRegistered = warpRegistered,
                        onRegisterWarp = onRegisterWarp,
                        onSaveSettings = onSaveSettings,
                        onRestartVpn = onRestartVpn,
                        onNavigateBack = { navController.popBackStack() },
                        onViewListContent = onViewListContent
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
