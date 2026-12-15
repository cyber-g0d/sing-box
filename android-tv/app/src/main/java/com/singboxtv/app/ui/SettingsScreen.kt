package com.singboxtv.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.singboxtv.app.ui.theme.FocusButton
import com.singboxtv.app.ui.theme.FocusCard
import com.singboxtv.app.ui.theme.TvError
import com.singboxtv.app.ui.theme.TvOnPrimary
import com.singboxtv.app.ui.theme.TvPrimary
import com.singboxtv.app.ui.theme.TvSuccess
import com.singboxtv.app.ui.theme.TvText
import com.singboxtv.app.ui.theme.TvTextSecondary
import com.singboxtv.app.ui.theme.TvWarning

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    listUrl: String,
    onListUrlChange: (String) -> Unit,
    updateIntervalMs: Long,
    onIntervalChange: (Long) -> Unit,
    warpRegistered: Boolean,
    onRegisterWarp: () -> Unit,
    onSaveSettings: (String, Long) -> Unit,
    onRestartVpn: () -> Unit,
    onNavigateBack: () -> Unit,
    onViewListContent: () -> Unit
) {
    Column(
        modifier = Modifier.padding(horizontal = 32.dp, vertical = 4.dp).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "Настройки маршрутизации",
            style = MaterialTheme.typography.headlineMedium,
        )

        // Ссылка на список адресов.
        Text(
            text = "Ссылка на список адресов",
            style = MaterialTheme.typography.labelLarge,
            color = TvTextSecondary,
        )
        var url by remember { mutableStateOf(listUrl) }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
        ) {
            TextField(
                value = url,
                onValueChange = { newUrl ->
                    url = newUrl
                    onListUrlChange(newUrl)
                },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(text = "https://пример.ру/list.txt") },
                singleLine = true,
                maxLines = 1,
            )
        }
        
        Text(
            text = "Формат: по одному домену или CIDR/IP на строку. Строки с # игнорируются.",
            style = MaterialTheme.typography.bodySmall,
            color = TvTextSecondary.copy(alpha = 0.7f),
        )

        FocusButton(
            onClick = onViewListContent,
            modifier = Modifier.fillMaxWidth(),
            enabled = listUrl.isNotEmpty(),
        ) {
            Text("Просмотреть содержимое списка", style = MaterialTheme.typography.labelLarge, color = TvOnPrimary)
        }

        var minutes by remember { mutableStateOf(updateIntervalMs / 60 / 1000) }
        androidx.compose.foundation.layout.Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Интервал обновления (мин):",
                style = MaterialTheme.typography.labelLarge,
                color = TvTextSecondary,
                modifier = Modifier.weight(1f)
            )
            FocusButton(
                onClick = { if (minutes > 15) minutes -= 15; onIntervalChange(minutes * 60 * 1000) },
                modifier = Modifier.width(130.dp),
            ) {
                Text("−15 мин", style = MaterialTheme.typography.labelLarge, color = TvOnPrimary)
            }
            Text(
                text = "$minutes",
                style = MaterialTheme.typography.bodyLarge,
                color = TvText,
                modifier = Modifier.width(70.dp)
            )
            FocusButton(
                onClick = { minutes += 15; onIntervalChange(minutes * 60 * 1000) },
                modifier = Modifier.width(130.dp),
            ) {
                Text("+15 мин", style = MaterialTheme.typography.labelLarge, color = TvOnPrimary)
            }
        }

        // WARP.
        androidx.compose.foundation.layout.Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "WARP ключ:",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(0.3f)
            )
            Text(
                text = if (warpRegistered) "Зарегистрирован" else "Не зарегистрирован",
                style = MaterialTheme.typography.labelLarge,
                color = if (warpRegistered) TvSuccess else TvWarning,
                modifier = Modifier.weight(0.7f)
            )
        }

        FocusButton(
            onClick = onRegisterWarp,
            modifier = Modifier.fillMaxWidth(),
            enabled = !warpRegistered,
        ) {
            Text("Зарегистрировать WARP ключ", style = MaterialTheme.typography.labelLarge, color = TvOnPrimary)
        }

        FocusButton(
            onClick = { onSaveSettings(url, minutes * 60 * 1000) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Применить и перезапустить", style = MaterialTheme.typography.labelLarge, color = TvOnPrimary)
        }

        FocusButton(
            onClick = onRestartVpn,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Перезапустить VPN", style = MaterialTheme.typography.labelLarge, color = TvOnPrimary)
        }

        FocusButton(
            onClick = onNavigateBack,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Назад", style = MaterialTheme.typography.labelLarge, color = TvOnPrimary)
        }
    }
}
