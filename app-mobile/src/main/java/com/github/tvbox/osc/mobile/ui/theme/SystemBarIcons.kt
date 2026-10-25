package com.github.tvbox.osc.mobile.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * 沉浸页系统栏图标亮度协调（PeekPro 每页 AnnotatedRegion<SystemUiOverlayStyle> 的等价物）：
 * 按背景动态切图标的页面各自声明一份，KoreplayApp 取栈顶声明生效，页面退出时摘除
 * 自己的声明回落主题基调 —— 先开的后退、后开的前退，声明互不覆盖。
 */
object SystemBarIcons {
    class Claim(lightIcons: Boolean) {
        var lightIcons by mutableStateOf(lightIcons)
    }

    val claims = mutableStateListOf<Claim>()

    /** null = 没有沉浸页声明，跟随主题（KoreplayApp 兜底） */
    val effective: Boolean? get() = claims.lastOrNull()?.lightIcons
}

/**
 * 声明当前页面背景该用浅色还是深色系统栏图标（状态栏+导航栏一起切，
 * 对应 PeekPro iconBrightness 状态栏与导航栏同源）。值变化原地更新，保持栈内位置。
 */
@Composable
fun SystemBarIconClaim(lightIcons: Boolean) {
    val claim = remember { SystemBarIcons.Claim(lightIcons) }
    SideEffect {
        claim.lightIcons = lightIcons
        if (!SystemBarIcons.claims.contains(claim)) SystemBarIcons.claims.add(claim)
    }
    DisposableEffect(Unit) {
        onDispose { SystemBarIcons.claims.remove(claim) }
    }
}

/** 背景色明暗粗判：均亮 < 0.5 视为深色底（浅色图标） */
internal fun Color.isDarkTone(): Boolean = (red + green + blue) / 3f < 0.5f
