package com.copyacgn.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF435E91),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE2FF),
    onPrimaryContainer = Color(0xFF101C3B),
    secondary = Color(0xFF765A2E),
    secondaryContainer = Color(0xFFFFDEA8),
    tertiary = Color(0xFF66568E),
    tertiaryContainer = Color(0xFFE9DDFF),
    background = Color(0xFFFBF8FF),
    surface = Color(0xFFFBF8FF),
    surfaceVariant = Color(0xFFE2E1EC),
    onSurfaceVariant = Color(0xFF45464F),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFACC7FF),
    primaryContainer = Color(0xFF2A4678),
    onPrimaryContainer = Color(0xFFDCE2FF),
    secondaryContainer = Color(0xFF5C4319),
    tertiaryContainer = Color(0xFF4D3E75),
    background = Color(0xFF121318),
    surface = Color(0xFF121318),
    surfaceVariant = Color(0xFF45464F),
    onSurfaceVariant = Color(0xFFC6C6D0),
)

@Composable
fun CopyAcgnTheme(
    darkThemeOverride: Boolean? = null,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkThemeOverride ?: isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
