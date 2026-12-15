package com.singboxtv.app.ui

import android.content.Context
import com.singboxtv.app.model.AppConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Общее состояние экранов. Синхронизируется с AppConfig (DataStore).
 */
object UiState {
    val listEntriesCount = MutableStateFlow(0)
    val listStatus = MutableStateFlow("")
    val warpRegistered = MutableStateFlow(false)
    val logTail = MutableStateFlow("")

    fun bindServiceRunning(context: Context): Flow<Boolean> {
        AppConfig.initialize(context)
        return AppConfig.serviceRunningFlow()
    }
}
