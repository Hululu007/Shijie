package com.github.tvbox.osc.mobile.reading.ui

/**
 * 兼容垫片（只转发，不持有状态）。
 *
 * 真实现已下沉到宿主契约包 [com.github.tvbox.osc.mobile.extension.ReadingFullscreen]：
 * ui 插件是可选安装项，扩展（audio / comic / novel）不得把共享状态寄存在 ui 里，
 * 否则 ui 插件一变，扩展就会被判「接口不兼容」，ui 未安装时还会 NoClassDefFoundError。
 *
 * 本类必须保留：已发布的扩展二进制是按 `reading.ui.ReadingFullscreen` 编译的，
 * 类名、访问标记与方法签名一改，插件兼容校验（PluginCompatibility.checkPair）就会失败。
 * 新代码请直接用 extension 包下的那一个；两边转发到同一份状态，不会出现两份 map。
 */
object ReadingFullscreen {
    fun set(tag: String, active: Boolean) =
        com.github.tvbox.osc.mobile.extension.ReadingFullscreen.set(tag, active)

    fun isActive(tag: String): Boolean =
        com.github.tvbox.osc.mobile.extension.ReadingFullscreen.isActive(tag)

    fun anyActive(): Boolean =
        com.github.tvbox.osc.mobile.extension.ReadingFullscreen.anyActive()

    fun setNavHidden(tag: String, hidden: Boolean) =
        com.github.tvbox.osc.mobile.extension.ReadingFullscreen.setNavHidden(tag, hidden)

    fun isNavHidden(tag: String): Boolean =
        com.github.tvbox.osc.mobile.extension.ReadingFullscreen.isNavHidden(tag)

    fun shouldHideHostNav(tag: String): Boolean =
        com.github.tvbox.osc.mobile.extension.ReadingFullscreen.shouldHideHostNav(tag)
}
