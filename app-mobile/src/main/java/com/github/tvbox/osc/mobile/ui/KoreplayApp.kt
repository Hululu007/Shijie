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
import com.github.tvbox.osc.mobile.MainActivity
import com.github.tvbox.osc.mobile.plugins.manager.PluginManagerScreen
import com.github.tvbox.osc.mobile.ui.settings.Disclaimer
import com.github.tvbox.osc.mobile.ui.settings.DisclaimerGate
import com.github.tvbox.osc.mobile.ui.theme.KoreplayTheme
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIcons
import com.github.tvbox.osc.mobile.ui.theme.ThemeState
import com.github.tvbox.osc.mobile.ui.theme.isDark

/** 主题外壳：沉浸页声明栈顶优先，无声明跟随深浅模式 */
@Composable
fun KoreplayApp(onDecline: () -> Unit = {}) {
    val config by ThemeState.config.collectAsStateWithLifecycle()
    val dark = config.isDark()
    val context = LocalContext.current
    val activity = context as? MainActivity
    val pluginManagerVisibleState = if (activity != null) {
        activity.pluginManagerVisible.collectAsStateWithLifecycle()
    } else {
        null
    }
    val pluginManagerVisible = pluginManagerVisibleState?.value == true
    val lightIcons = SystemBarIcons.effective ?: dark

    LaunchedEffect(lightIcons) {
        val activity = context as? ComponentActivity ?: return@LaunchedEffect
        // 透明底 + 图标亮度：浅色图标 = SystemBarStyle.dark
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

    KoreplayTheme(config) {
        var accepted by remember { mutableStateOf(Disclaimer.isAccepted()) }
        if (accepted) {
            MobileRoot()
            if (activity != null && pluginManagerVisible) {
                val pluginManagerState by activity.pluginManagerState.collectAsStateWithLifecycle()
                PluginManagerScreen(
                    state = pluginManagerState,
                    canReturn = true,
                    onBack = activity::closePluginManager,
                    onChooseFile = activity::choosePluginFiles,
                    onDownload = activity::downloadPlugin,
                    onCancel = activity::cancelPluginDownload,
                    onRemove = activity::removePlugin,
                    onDismissMessage = activity::dismissPluginMessage,
                    onClose = activity::closePluginManagerProcess,
                )
            }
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
