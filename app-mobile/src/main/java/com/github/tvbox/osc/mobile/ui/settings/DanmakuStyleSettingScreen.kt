package com.github.tvbox.osc.mobile.ui.settings

import androidx.compose.runtime.Composable
import com.github.tvbox.osc.mobile.ui.danmaku.DanmakuStyleEditor
import com.github.tvbox.osc.mobile.ui.danmaku.rememberDanmakuStyleState

/** 设置 → 弹幕外观：配色、色池、渐变、字体；正在播放的弹幕下次重绘时生效 */
@Composable
fun DanmakuStyleSettingScreen(onBack: () -> Unit) {
    val state = rememberDanmakuStyleState()
    SettingsPage(
        title = "弹幕外观",
        onBack = onBack,
        intro = "配色、色池、渐变、字体和描边；正在播放的弹幕下次重绘时生效，播放器弹幕面板里也能改。",
        actions = { SettingsTopAction("恢复默认", onClick = { state.reset() }) },
    ) {
        SettingsGroup {
            SettingsBlock(divider = false) {
                DanmakuStyleEditor(state, showReset = false)
            }
        }
    }
}
