package com.singboxtv.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.singboxtv.app.model.AppConfig
import com.singboxtv.app.service.SingBoxRunner
import com.singboxtv.app.ui.theme.FocusButton
import com.singboxtv.app.ui.theme.TvOnPrimary
import com.singboxtv.app.ui.theme.TvSurface
import com.singboxtv.app.ui.theme.TvText
import com.singboxtv.app.ui.theme.TvTextSecondary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun LogScreen(
    onNavigateBack: () -> Unit
) {
    var logText by remember { mutableStateOf("Загрузка логов...") }
    var autoRefresh by remember { mutableStateOf(true) }
    val scope = remember { CoroutineScope(Dispatchers.Main + Job()) }

    // Загрузка логов
    fun loadLogs() {
        scope.launch(Dispatchers.IO) {
            val context = AppConfig.context ?: return@launch
            val runner = SingBoxRunner(context)
            val filesDir = context.filesDir
            val text = runner.readLog(filesDir)
            logText = if (text.isNotEmpty()) text else "Логи пусты"
        }
    }

    // Автообновление логов каждые 3 секунды
    androidx.compose.runtime.LaunchedEffect(autoRefresh) {
        if (autoRefresh) {
            scope.launch {
                while (autoRefresh) {
                    loadLogs()
                    kotlinx.coroutines.delay(3000)
                }
            }
        }
    }

    // Начальная загрузка
    androidx.compose.runtime.LaunchedEffect(Unit) {
        loadLogs()
    }

    Column(
        modifier = Modifier.padding(32.dp).fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Логи sing-box",
            style = MaterialTheme.typography.headlineMedium,
        )

        FocusButton(
            onClick = { autoRefresh = !autoRefresh },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = if (autoRefresh) "Автообновление: ВКЛ" else "Автообновление: ВЫКЛ",
                style = MaterialTheme.typography.labelLarge,
                color = TvOnPrimary
            )
        }

        FocusButton(
            onClick = { loadLogs() },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Обновить сейчас", style = MaterialTheme.typography.labelLarge, color = TvOnPrimary)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(TvSurface)
                .padding(16.dp),
            contentAlignment = Alignment.TopStart
        ) {
            Text(
                text = logText,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    fontSize = 12.sp
                ),
                color = TvText,
                maxLines = Int.MAX_VALUE,
                overflow = TextOverflow.Visible,
                textAlign = TextAlign.Start,
                modifier = Modifier.fillMaxWidth()
            )
        }

        FocusButton(
            onClick = onNavigateBack,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Назад", style = MaterialTheme.typography.labelLarge, color = TvOnPrimary)
        }
    }
}