package com.github.tvbox.osc.mobile.ui.home.rfw

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 探针：首页轮播每个子项自带的 openRecommend index 是否等于它在推荐列表里的位置。
 *
 * 背景：真机 1.0.38 上首页轮播显示「本地测试漫画」时点开的是第一本小说，
 * 需要先确认「主题子项自带 index」这一层是对的，还是从数据绑定起就错。
 */
class RfwPeekTapIndexProbeTest {

    private fun flatten(root: RfwElement, out: MutableList<RfwElement>) {
        out += root
        root.args.forEach { (_, v) ->
            when (v) {
                is RfwElement -> flatten(v, out)
                is List<*> -> v.filterIsInstance<RfwElement>().forEach { flatten(it, out) }
            }
        }
    }

    @Test
    fun peekChildrenCarryOwnIndex() {
        val theme = RfwFixtures.theme("雪境玻璃")
        val library = RfwParser(theme).parseLibrary()
        val runtime = RfwRuntime(listOf(library))
        val state = RfwFixtures.state()
        val root = runtime.render(data = RfwFixtures.data(state))!!

        val all = mutableListOf<RfwElement>()
        flatten(root, all)

        val taps = all.mapNotNull { el ->
            (el.args["onTap"] as? RfwEvent)?.takeIf { it.name == "openRecommend" }?.let { el to it }
        }
        println("PROBE openRecommend handlers = ${taps.size}")
        val indices = taps.map { (_, ev) -> ev.arguments["index"] }
        println("PROBE indices = $indices")

        // 推荐 6 部：每个子项应带自己的位置，且顺序不乱（用逐项比较，避免 List 实现类型不同带来的假红）
        assertEquals(6, taps.size)
        taps.forEachIndexed { position, (_, ev) ->
            assertEquals("第 $position 个 hero 的 index", position, (ev.arguments["index"] as? Number)?.toInt())
        }
    }
}
