package com.github.tvbox.osc.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

// 只做深色，不做浅色主题
private val KoreplayDarkScheme = darkColorScheme(
    primary = Amber,
    onPrimary = Ink,
    secondary = AmberDim,
    onSecondary = Ink,
    background = Ink,
    onBackground = TextPrimary,
    surface = InkElevated,
    onSurface = TextPrimary,
    surfaceVariant = InkGlass,
    onSurfaceVariant = TextSecondary,
    outline = InkLine,
)

@Composable
fun KoreplayTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = KoreplayDarkScheme,
        typography = KoreplayTypography,
        content = content,
    )
}
