package com.gcomic.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** 清真绿主题色：主色与强调色统一为清真绿系 */
private val HalalGreen = Color(0xFF0E9A4C)
private val HalalGreenDark = Color(0xFF08492A)

private val LightColors = lightColorScheme(
    primary = HalalGreen,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3F0DE),
    onPrimaryContainer = HalalGreenDark,
    secondary = Color(0xFF2E4A3A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCEFE3),
    onSecondaryContainer = HalalGreenDark,
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF1A1D26),
    surface = Color.White,
    onSurface = Color(0xFF1A1D26),
    surfaceVariant = Color(0xFFE9F2EC),
    onSurfaceVariant = Color(0xFF54635A)
)

@Composable
fun GComicTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        typography = Typography(),
        content = content
    )
}
