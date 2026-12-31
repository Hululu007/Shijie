package com.github.tvbox.osc.mobile.extension

import androidx.compose.runtime.mutableStateMapOf

/**
 * 阅读类扩展共享的全屏与导航栏显隐状态（宿主契约层）。
 *
 * 归属 [com.github.tvbox.osc.mobile.extension]，按 mobile-protection 的 classCapability
 * 规则随宿主本体发布：ui 插件是可选安装项，扩展不能把状态寄存在 ui 里，否则 ui 一变、
 * 扩展立刻报「接口不兼容」，且 ui 未安装时扩展会 NoClassDefFoundError。
 *
 * - [states]：阅读器/播放器全屏状态，同时收起宿主导航栏与听书悬浮条，避免遮挡正文；
 * - [navHiddenStates]：二级子页（详情 / 搜索 / 书架 / 历史 / 下载）状态，仅收起宿主导航栏，
 *   保留听书悬浮条可用，避免详情页底部按钮与宿主底部导航栏重叠。
 */
object ReadingFullscreen {
    private val states = mutableStateMapOf<String, Boolean>()
    private val navHiddenStates = mutableStateMapOf<String, Boolean>()

    fun set(tag: String, active: Boolean) {
        if (active) states[tag] = true else states.remove(tag)
    }

    fun isActive(tag: String): Boolean = states[tag] == true

    fun anyActive(): Boolean = states.isNotEmpty()

    fun setNavHidden(tag: String, hidden: Boolean) {
        if (hidden) navHiddenStates[tag] = true else navHiddenStates.remove(tag)
    }

    fun isNavHidden(tag: String): Boolean = navHiddenStates[tag] == true

    fun shouldHideHostNav(tag: String): Boolean = isActive(tag) || isNavHidden(tag)
}
