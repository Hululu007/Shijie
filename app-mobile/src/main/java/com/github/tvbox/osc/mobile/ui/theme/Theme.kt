package com.github.tvbox.osc.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

// 只做浅色，不跟随系统深色模式
private val KoreplayLightScheme = lightColorScheme(
    primary = Amber,
    onPrimary = Surface,
    secondary = AmberSoft,
    onSecondary = TextPrimary,
    background = Canvas,
    onBackground = TextPrimary,
    surface = Surface,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceAlt,
    onSurfaceVariant = TextSecondary,
    outline = Line,
)

@Composable
fun KoreplayTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = KoreplayLightScheme,
        typography = KoreplayTypography,
        content = content,
    )
}
