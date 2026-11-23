package com.github.tvbox.osc.mobile.ui.player

import android.content.Context
import com.github.tvbox.osc.player.danmu.DanmakuFlagsHook
import master.flame.danmaku.danmaku.model.android.DanmakuContext
import master.flame.danmaku.danmaku.parser.BaseDanmakuParser
import master.flame.danmaku.ui.widget.DanmakuView
import java.util.concurrent.atomic.AtomicBoolean

/**
 * DFM 0.9.25 的默认 Choreographer 更新每帧至少推进 16 ms，在 90/120 Hz 屏幕上
 * 会让弹幕时钟超前。最后一条滚出后，空屏分支又将时钟拉回实际时间，旧弹幕随即重现。
 * 使用引擎自带的 Handler 更新（会补足帧间隔），使时间推进不再由屏幕刷新率决定。
 *
 * 另外弹幕层重建（关掉再打开、seek、重新 prepare）后，绘制前把显示参数补发一遍。
 */
internal class MobileDanmakuView(context: Context) : DanmakuView(context), DanmakuFlagsHook {
    private var flagsApplier: Runnable? = null
    private val flagsDirty = AtomicBoolean(false)

    override fun prepare(parser: BaseDanmakuParser, config: DanmakuContext) {
        // 每次加载都在 DrawHandler.prepare() 前配置，普通 XML 和实时弹幕共用此入口。
        config.updateMethod = UPDATE_IN_HANDLER
        flagsDirty.set(true)
        super.prepare(parser, config)
    }

    override fun seekTo(ms: Long?) {
        flagsDirty.set(true)
        super.seekTo(ms)
    }

    override fun setFlagsApplier(applier: Runnable?) {
        flagsApplier = applier
        flagsDirty.set(true)
    }

    override fun drawDanmakus(): Long {
        // 绘制跑在引擎自己的线程上，参数在这里补发不会跟绘制抢过滤器
        if (flagsDirty.compareAndSet(true, false)) flagsApplier?.run()
        return super.drawDanmakus()
    }

    private companion object {
        // DanmakuContext.updateMethod：0 = Choreographer，1 = 独立线程，2 = Handler。
        const val UPDATE_IN_HANDLER: Byte = 2
    }
}
