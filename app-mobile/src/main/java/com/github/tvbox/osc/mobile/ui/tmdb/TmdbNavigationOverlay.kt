package com.github.tvbox.osc.mobile.ui.tmdb

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.TmdbRoute
import com.github.tvbox.osc.mobile.ui.adaptive.windowLayout
import com.github.tvbox.osc.mobile.ui.anim.AppMotion
import com.github.tvbox.osc.mobile.ui.theme.HideSystemBars
import com.github.tvbox.osc.mobile.ui.theme.LocalSystemBarIconClaimsEnabled
import com.github.tvbox.osc.mobile.ui.theme.ShowTransparentStatusBar

/** 保留底层页面，系统栏按目标路由交接，覆盖层始终占满窗口。 */
@Composable
internal fun TmdbNavigationOverlay(
    top: TmdbRoute?,
    forward: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (TmdbRoute) -> Unit,
) {
    // 样式二让海报延伸到透明状态栏下方，时间和电量始终可见；
    // 其他详情样式继续使用原有沉浸行为。请求放在转场外以立即交接窗口。
    if (top is TmdbRoute.Detail && windowLayout().landscape) {
        if (TmdbStore.style2Enabled) ShowTransparentStatusBar() else HideSystemBars()
    }
    AnimatedContent(
        targetState = top,
        modifier = modifier.fillMaxSize(),
        transitionSpec = {
            val entering = when {
                targetState == null -> false
                initialState == null -> true
                else -> forward
            }
            // 空目标不产生布局，禁用默认的弹簧尺寸动画，避免右滑时同时缩向零并裁切。
            (if (entering) AppMotion.pageForward() else AppMotion.pageBackward()).using(null)
        },
        label = "tmdbOverlay",
    ) { route ->
        if (route != null) {
            CompositionLocalProvider(LocalSystemBarIconClaimsEnabled provides (route == top)) {
                Box(Modifier.fillMaxSize().background(Color.Black)) { content(route) }
            }
        }
    }
}
