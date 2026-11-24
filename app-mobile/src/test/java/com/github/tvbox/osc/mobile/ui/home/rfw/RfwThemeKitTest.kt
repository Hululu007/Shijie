package com.github.tvbox.osc.mobile.ui.home.rfw

import com.github.tvbox.osc.mobile.data.ListDisplayStyle
import com.github.tvbox.osc.mobile.data.LoadPhase
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 全部内置主题的兼容性总检：每套模板在 7 种显示样式 × 有无推荐 × 筛选展开与否 × 横竖屏 × 加载状态下都要
 * 1) 解析零错误 2) 求值出元素树 3) 只用到宿主组件（RfwCatalog 里有的）。
 * 数据走真实的 RfwHomeData.build，和运行时同一份契约。
 */
class RfwThemeKitTest {

    @Test
    fun allTemplatesParseAndEvaluate() {
        val themes = RfwFixtures.themes()
        assertTrue("应当有内置主题", themes.size >= 16)

        val failures = ArrayList<String>()
        val unknown = sortedMapOf<String, MutableSet<String>>()
        var evaluations = 0
        var maxNodes = 0

        themes.forEach { (name, source) ->
            val compiled = RfwCompiledTheme.compile(RfwTheme(name, name, true, source))
            if (compiled == null) {
                failures += "$name 解析失败：" + runCatching { RfwParser(RfwCompiledTheme.normalize(source)).parseLibrary() }.exceptionOrNull()?.message
                return@forEach
            }
            ListDisplayStyle.entries.forEach { style ->
                listOf(true, false).forEach { hasRecommend ->
                    listOf(false, true).forEach { showFilters ->
                        listOf(400.0 to 890.0, 890.0 to 400.0, 1280.0 to 800.0).forEach { (w, h) ->
                            listOf(LoadPhase.Ready, LoadPhase.Loading).forEach { phase ->
                                evaluations += 1
                                val label = "$name[${style.key},推荐=$hasRecommend,筛选=$showFilters,${w.toInt()}x${h.toInt()},$phase]"
                                try {
                                    val state = RfwFixtures.state(style, hasRecommend, showFilters, listPhase = phase)
                                    val root = compiled.runtime.render(data = RfwFixtures.data(state, w, h))
                                    if (root == null) {
                                        failures += "$label 求值为空"
                                    } else {
                                        maxNodes = maxOf(maxNodes, countNodes(root))
                                        collectTypes(root).filterNot { it in RfwCatalog.ALL }.forEach { type ->
                                            unknown.getOrPut(type) { sortedSetOf() } += name
                                        }
                                    }
                                } catch (e: Exception) {
                                    failures += "$label 求值失败：${e.message}"
                                }
                            }
                        }
                    }
                }
            }
        }

        println("=== 主题 ${themes.size} 套，求值 $evaluations 次，最大节点数 $maxNodes")
        assertTrue("有主题没跑通：\n" + failures.take(30).joinToString("\n"), failures.isEmpty())
        assertTrue("有组件还没实现：$unknown", unknown.isEmpty())
    }

    private fun collectTypes(element: RfwElement): Set<String> {
        val out = sortedSetOf<String>()
        fun walk(node: RfwElement) {
            out += node.type
            node.args.values.forEach { value ->
                when (value) {
                    is RfwElement -> walk(value)
                    is List<*> -> value.filterIsInstance<RfwElement>().forEach(::walk)
                }
            }
        }
        walk(element)
        return out
    }

    private fun countNodes(element: RfwElement): Int {
        var count = 1
        element.args.values.forEach { value ->
            when (value) {
                is RfwElement -> count += countNodes(value)
                is List<*> -> value.filterIsInstance<RfwElement>().forEach { count += countNodes(it) }
            }
        }
        return count
    }
}
