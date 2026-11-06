package com.github.tvbox.osc.mobile.ui.settings

import com.orhanobut.hawk.Hawk

/**
 * 壳子弹幕服务地址（设置页 → 弹幕外观）。键名与 PeekPro 后台下发的 danmaku_shell_base 一致，
 * 以前放在「高级配置」里，搬家后已填的地址不受影响。
 */
object DanmakuServiceConfig {

    private const val KEY_DANMAKU_SHELL_BASE = "danmaku_shell_base"

    /** 壳子弹幕服务地址（弹幕搜索 /detail /dm） */
    var danmakuShellBase: String
        get() = Hawk.get(KEY_DANMAKU_SHELL_BASE, "").trim()
        set(value) {
            val normalized = value.trim().trimEnd('/')
            if (normalized.isEmpty()) Hawk.delete(KEY_DANMAKU_SHELL_BASE) else Hawk.put(KEY_DANMAKU_SHELL_BASE, normalized)
        }

    val danmakuShellAvailable: Boolean get() = danmakuShellBase.isNotEmpty()
}
