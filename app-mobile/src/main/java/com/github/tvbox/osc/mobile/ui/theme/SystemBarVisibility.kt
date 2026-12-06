package com.github.tvbox.osc.mobile.ui.theme

import android.view.Window
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.WeakHashMap

/** 同一窗口的详情与全屏播放器共享隐藏请求，释放其中一个不会显示另一个仍需要隐藏的系统栏。 */
private object HiddenSystemBars {
    private class Owners(window: Window) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        private val insets = ViewCompat.getRootWindowInsets(window.decorView)
        val statusVisible = insets?.isVisible(WindowInsetsCompat.Type.statusBars()) ?: true
        val navigationVisible = insets?.isVisible(WindowInsetsCompat.Type.navigationBars()) ?: true
        val behavior = controller.systemBarsBehavior
        val tokens = mutableSetOf<Any>()
    }

    private val windows = WeakHashMap<Window, Owners>()

    fun acquire(window: Window, token: Any) {
        val owners = windows.getOrPut(window) { Owners(window) }
        owners.tokens.add(token)
        owners.controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        owners.controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    fun release(window: Window, token: Any) {
        val owners = windows[window] ?: return
        owners.tokens.remove(token)
        if (owners.tokens.isNotEmpty()) return
        windows.remove(window)
        owners.controller.systemBarsBehavior = owners.behavior
        with(owners.controller) {
            if (owners.statusVisible) show(WindowInsetsCompat.Type.statusBars())
            else hide(WindowInsetsCompat.Type.statusBars())
            if (owners.navigationVisible) show(WindowInsetsCompat.Type.navigationBars())
            else hide(WindowInsetsCompat.Type.navigationBars())
        }
    }
}

/** 生命周期由宿主决定；导航覆盖层应放在 AnimatedContent 外，按目标路由交接。 */
@Composable
internal fun HideSystemBars() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val token = Any()
        HiddenSystemBars.acquire(window, token)
        onDispose { HiddenSystemBars.release(window, token) }
    }
}
