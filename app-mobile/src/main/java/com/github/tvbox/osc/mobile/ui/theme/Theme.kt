package com.github.tvbox.osc.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

// 浅色：冷调白底
private val KoreplayLightScheme = lightColorScheme(
    primary = Amber,
    onPrimary = Surface,
    primaryContainer = AmberSoft,
    onPrimaryContainer = AmberDeep,
    secondary = AmberSoft,
    onSecondary = AmberDeep,
    background = Canvas,
    onBackground = TextPrimary,
    surface = Surface,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceAlt,
    onSurfaceVariant = TextSecondary,
    surfaceContainer = Surface,
    surfaceContainerHigh = Surface,
    surfaceContainerHighest = SurfaceAlt,
    outline = TextTertiary,
    outlineVariant = Line,
)

// 深色：近黑底
private val KoreplayDarkScheme = darkColorScheme(
    primary = NightAmber,
    onPrimary = NightOnAmber,
    primaryContainer = NightAmberSoft,
    onPrimaryContainer = NightAmber,
    secondary = NightAmberSoft,
    onSecondary = NightAmber,
    background = NightCanvas,
    onBackground = NightTextPrimary,
    surface = NightSurface,
    onSurface = NightTextPrimary,
    surfaceVariant = NightSurfaceAlt,
    onSurfaceVariant = NightTextSecondary,
    surfaceContainer = NightSurface,
    surfaceContainerHigh = NightSurfaceAlt,
    surfaceContainerHighest = NightSurfaceAlt,
    outline = NightTextTertiary,
    outlineVariant = NightLine,
)

@Composable
fun KoreplayTheme(darkTheme: Boolean = false, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) KoreplayDarkScheme else KoreplayLightScheme,
        typography = KoreplayTypography,
        content = content,
    )
}
