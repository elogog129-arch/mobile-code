package com.elogog.mobilecode.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val MobileCodeColors = lightColorScheme(
    primary = Color(0xFF386AFF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE5FF),
    onPrimaryContainer = Color(0xFF001B4D),
    secondary = Color(0xFF535F70),
    background = Color(0xFFFEFBFF),
    onBackground = Color(0xFF1B1C1E),
    surface = Color(0xFFFEFBFF),
    onSurface = Color(0xFF1B1C1E),
    surfaceVariant = Color(0xFFE0E2EC),
    onSurfaceVariant = Color(0xFF44474E)
)

@Composable
fun MobileCodeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MobileCodeColors,
        typography = Typography(),
        content = content
    )
}
