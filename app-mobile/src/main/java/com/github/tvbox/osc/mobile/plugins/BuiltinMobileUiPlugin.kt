package com.github.tvbox.osc.mobile.plugins

import androidx.activity.compose.setContent
import com.github.tvbox.osc.mobile.MainActivity
import com.github.tvbox.osc.mobile.ui.KoreplayApp
import com.github.tvbox.osc.mobile.ui.player.PipController
import com.github.tvbox.osc.mobile.ui.theme.ThemeState

class BuiltinMobileUiPlugin : MobileUiPlugin {
    override fun fontScale(): Float = ThemeState.config.value.fontScale.factor.also { ThemeState.appliedFontFactor = it }

    override fun mount(activity: MainActivity) {
        PipController.attach(activity)
        activity.setContent { KoreplayApp(onDecline = { activity.finishFromUserBack() }) }
    }

    override fun onUserLeave(activity: MainActivity) = PipController.onUserLeaveHint(activity)
    override fun onPictureInPicture(active: Boolean) = PipController.onModeChanged(active)
    override fun unmount(activity: MainActivity) = PipController.detach(activity)
}
