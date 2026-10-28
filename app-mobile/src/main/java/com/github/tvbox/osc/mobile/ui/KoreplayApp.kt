package com.github.tvbox.osc.mobile.ui

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.ui.settings.Disclaimer
import com.github.tvbox.osc.mobile.ui.settings.DisclaimerGate
import com.github.tvbox.osc.mobile.ui.theme.KoreplayTheme
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIcons
import com.github.tvbox.osc.mobile.ui.theme.ThemeState

/** 主题外壳：沉浸页声明栈顶优先（PeekPro AnnotatedRegion），无声明跟随深色开关 */
@Composable
fun KoreplayApp(onDecline: () -> Unit = {}) {
    val dark by ThemeState.dark.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lightIcons = SystemBarIcons.effective ?: !dark

    LaunchedEffect(lightIcons) {
        val activity = context as? ComponentActivity ?: return@LaunchedEffect
        // 透明底 + 图标亮度：浅色图标 = SystemBarStyle.dark（PeekPro iconBrightness 语义）
        val style = if (lightIcons) {
            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        }
        activity.enableEdgeToEdge(
            statusBarStyle = style,
            navigationBarStyle = style,
        )
    }

    KoreplayTheme(darkTheme = dark) {
        var accepted by remember { mutableStateOf(Disclaimer.isAccepted()) }
        if (accepted) {
            MobileRoot()
        } else {
            DisclaimerGate(
                onAccept = {
                    Disclaimer.accept()
                    accepted = true
                },
                onDecline = onDecline,
            )
        }
    }
}
