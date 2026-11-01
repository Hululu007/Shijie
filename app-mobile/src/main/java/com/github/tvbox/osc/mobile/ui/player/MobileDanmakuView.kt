package com.github.tvbox.osc.mobile.ui.player

import android.content.Context
import master.flame.danmaku.danmaku.model.android.DanmakuContext
import master.flame.danmaku.danmaku.parser.BaseDanmakuParser
import master.flame.danmaku.ui.widget.DanmakuView

/**
 * DFM 0.9.25 的默认 Choreographer 更新每帧至少推进 16 ms，在 90/120 Hz 屏幕上
 * 会让弹幕时钟超前。最后一条滚出后，空屏分支又将时钟拉回实际时间，旧弹幕随即重现。
 * 使用引擎自带的 Handler 更新（会补足帧间隔），使时间推进不再由屏幕刷新率决定。
 */
internal class MobileDanmakuView(context: Context) : DanmakuView(context) {
    override fun prepare(parser: BaseDanmakuParser, config: DanmakuContext) {
        // 每次加载都在 DrawHandler.prepare() 前配置，普通 XML 和实时弹幕共用此入口。
        config.updateMethod = UPDATE_IN_HANDLER
        super.prepare(parser, config)
    }

    private companion object {
        // DanmakuContext.updateMethod：0 = Choreographer，1 = 独立线程，2 = Handler。
        const val UPDATE_IN_HANDLER: Byte = 2
    }
}
