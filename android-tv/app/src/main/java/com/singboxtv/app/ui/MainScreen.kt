package com.singboxtv.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.singboxtv.app.ui.theme.FocusButton
import com.singboxtv.app.ui.theme.FocusCard
import com.singboxtv.app.ui.theme.TvError
import com.singboxtv.app.ui.theme.TvOnPrimary
import com.singboxtv.app.ui.theme.TvSuccess
import com.singboxtv.app.ui.theme.TvText
import com.singboxtv.app.ui.theme.TvTextSecondary
import com.singboxtv.app.ui.theme.TvWarning

@Composable
fun MainScreen(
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
    onMessageDismiss: () -> Unit
) {
    val snackbarHost = remember { SnackbarHostState() }

    // Показываем временное сообщение (например, "список обновлён").
    LaunchedEffect(message) {
        if (message != null) {
            snackbarHost.showSnackbar(message)
            onMessageDismiss()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .padding(horizontal = 32.dp, vertical = 4.dp)
            .fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {

        // Статус службы.
        Text(
            text = if (serviceRunning) "Статус: работает" else "Статус: остановлено",
            style = MaterialTheme.typography.headlineMedium,
            color = if (serviceRunning) TvSuccess else TvError,
        )

        Text(
            text = listStatus,
            style = MaterialTheme.typography.bodyMedium,
            color = TvTextSecondary,
        )

        // WARP статус с кнопкой регистрации если не зарегистрирован
        androidx.compose.foundation.layout.Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "WARP ключ: ${if (warpRegistered) "зарегистрирован" else "не зарегистрирован"}",
                style = MaterialTheme.typography.bodyMedium,
                color = if (warpRegistered) TvSuccess else TvWarning,
                modifier = Modifier.weight(1f)
            )
            FocusButton(
                onClick = onRegisterWarp,
                modifier = Modifier.width(180.dp),
                enabled = !warpRegistered,
            ) {
                Text("Зарег. WARP", style = MaterialTheme.typography.labelMedium, color = TvOnPrimary)
            }
        }

        // Основная кнопка включения/выключения.
        FocusButton(
            onClick = { if (serviceRunning) onStopVpn() else onStartVpn() },
            modifier = Modifier.fillMaxWidth(),
            enabled = true, // Всегда можно включить/выключить
        ) {
            Text(
                text = if (serviceRunning) "Выключить" else "Включить",
                style = MaterialTheme.typography.labelLarge,
                color = TvOnPrimary
            )
        }

        // Режим маршрутизации.
        FocusCard(
            modifier = Modifier.fillMaxWidth()
        ) {
            androidx.compose.foundation.layout.Row(
                modifier = Modifier.padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Режим:",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(0.2f)
                )
                Text(
                    text = if (listEntriesCount > 0) {
                        "Через WARP ($listEntriesCount адрес(ов))"
                    } else {
                        "Прямое соединение (список пуст)"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = TvText,
                    modifier = Modifier.weight(0.8f)
                )
            }
        }

        FocusButton(
            onClick = onRefreshList,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Обновить список адресов", style = MaterialTheme.typography.labelLarge, color = TvOnPrimary)
        }

        FocusButton(
            onClick = onNavigateSettings,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("⚙ Настройки", style = MaterialTheme.typography.labelLarge, color = TvOnPrimary)
        }

        FocusButton(
            onClick = onNavigateLogs,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("📋 Логи", style = MaterialTheme.typography.labelLarge, color = TvOnPrimary)
        }
    }
    SnackbarHost(
        hostState = snackbarHost,
        modifier = Modifier.align(Alignment.BottomCenter)
    )
    }
}
