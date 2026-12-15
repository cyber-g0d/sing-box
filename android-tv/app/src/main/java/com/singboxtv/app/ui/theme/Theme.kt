package com.singboxtv.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.interaction.MutableInteractionSource

@Composable
fun SingBoxTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = tvColors(),
        typography = TvTypography,
        content = content
    )
}

private fun tvColors() = androidx.compose.material3.darkColorScheme(
    primary = TvPrimary,
    onPrimary = TvOnPrimary,
    primaryContainer = TvPrimary.copy(alpha = 0.1f),
    onPrimaryContainer = TvOnPrimary,
    secondary = TvPrimary,
    onSecondary = TvOnPrimary,
    secondaryContainer = TvPrimary.copy(alpha = 0.1f),
    onSecondaryContainer = TvOnPrimary,
    tertiary = TvPrimary,
    onTertiary = TvOnPrimary,
    tertiaryContainer = TvPrimary.copy(alpha = 0.1f),
    onTertiaryContainer = TvOnPrimary,
    error = TvError,
    onError = TvOnPrimary,
    errorContainer = TvError.copy(alpha = 0.1f),
    onErrorContainer = TvOnPrimary,
    background = TvBackground,
    onBackground = TvText,
    surface = TvSurface,
    onSurface = TvText,
    surfaceVariant = TvSurfaceElevated,
    onSurfaceVariant = TvTextSecondary,
    outline = TvDivider,
    outlineVariant = TvDivider.copy(alpha = 0.5f),
    scrim = Color.Black,
    inverseSurface = TvOnPrimary,
    inverseOnSurface = TvBackground,
    inversePrimary = TvPrimary
)

/**
 * ТВ-экран с тёмной темой. Минимальные отступы для TV.
 */
@Composable
fun TvScreen(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Top
        ) {
            Text(
                text = "SingBox TV",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                contentAlignment = Alignment.TopStart
            ) {
                content()
            }
        }
    }
}

/**
 * Карточка с подсветкой при фокусе (для пульта).
 */
@Composable
fun FocusCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    
    Surface(
        modifier = modifier
            .focusRequester(focusRequester)
            .focusProperties {
                canFocus = true
            }
            .onFocusChanged { focusState ->
                isFocused = focusState.hasFocus
            }
            .background(if (isFocused) TvSurfaceElevated else TvSurface)
            .border(
                if (isFocused) 2.dp else 0.dp,
                if (isFocused) TvFocusBorder else Color.Transparent,
            )
            .padding(8.dp),
        color = Color.Unspecified,
        content = content
    )
}

/**
 * Фокусируемая кнопка для TV пульта с визуальной обратной связью.
 */
@Composable
fun FocusButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    
    Box(
        modifier = modifier
            .focusRequester(focusRequester)
            .focusProperties {
                canFocus = true
            }
            .onFocusChanged { focusState ->
                isFocused = focusState.hasFocus
            }
            .fillMaxWidth()
            .background(
                if (!enabled) TvSurface
                else if (isFocused) TvPrimary
                else TvSurfaceElevated
            )
            .border(
                if (isFocused) 2.dp else 0.dp,
                if (isFocused) TvFocusBorder else Color.Transparent,
            )
            .padding(horizontal = 12.dp, vertical = 5.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
