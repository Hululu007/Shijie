@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.github.tvbox.osc.mobile.ui.tmdb

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val Style2LandscapeHeroOffset = 40.dp

internal fun tmdbStyle2LandscapeHeroHeight(screenHeight: Dp): Dp =
    (screenHeight * .76f).coerceAtLeast(300.dp) + Style2LandscapeHeroOffset

/**
 * 横屏海报绘制到透明状态栏下方，只有按钮、文字和弹出菜单避让系统栏与挖孔。
 * 使用稳定的系统栏尺寸，进出全屏播放器时不会因可见性变化推动详情内容。
 */
@Composable
internal fun tmdbStyle2ContentInsets(landscape: Boolean): WindowInsets =
    if (landscape) WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout) else WindowInsets.safeDrawing
