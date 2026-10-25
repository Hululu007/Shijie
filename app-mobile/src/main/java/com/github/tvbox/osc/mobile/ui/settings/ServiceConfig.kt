package com.github.tvbox.osc.mobile.ui.settings

import com.orhanobut.hawk.Hawk

/**
 * 三项远程服务地址（设置页 → 高级配置）。
 * 键名与 PeekPro 后台下发的配置字段一一对应：
 * 壳子弹幕 danmaku_shell_base / 追更日历 zhuiju_service_base / 豆瓣剧评 douban_review_service_base。
 */
object ServiceConfig {

    private const val KEY_DANMAKU_SHELL_BASE = "danmaku_shell_base"
    private const val KEY_ZHUIJU_BASE = "zhuiju_service_base"
    private const val KEY_DOUBAN_REVIEW_BASE = "douban_review_service_base"

    /** 去空白、去末尾斜杠；空返回空串 */
    fun normalize(raw: String): String = raw.trim().trimEnd('/')

    private fun load(key: String): String = Hawk.get(key, "").trim()

    private fun store(key: String, value: String) {
        val normalized = normalize(value)
        if (normalized.isEmpty()) Hawk.delete(key) else Hawk.put(key, normalized)
    }

    /** 壳子弹幕服务地址（弹幕搜索 /detail /dm） */
    var danmakuShellBase: String
        get() = load(KEY_DANMAKU_SHELL_BASE)
        set(value) = store(KEY_DANMAKU_SHELL_BASE, value)

    /** 追更日历服务地址（/search /calendar /health） */
    var zhuijuBase: String
        get() = load(KEY_ZHUIJU_BASE)
        set(value) = store(KEY_ZHUIJU_BASE, value)

    /** 豆瓣剧评服务地址（/search /subject /interests /reviews /review） */
    var doubanReviewBase: String
        get() = load(KEY_DOUBAN_REVIEW_BASE)
        set(value) = store(KEY_DOUBAN_REVIEW_BASE, value)

    val danmakuShellAvailable: Boolean get() = danmakuShellBase.isNotEmpty()
    val zhuijuAvailable: Boolean get() = zhuijuBase.isNotEmpty()
    val doubanReviewAvailable: Boolean get() = doubanReviewBase.isNotEmpty()
}
