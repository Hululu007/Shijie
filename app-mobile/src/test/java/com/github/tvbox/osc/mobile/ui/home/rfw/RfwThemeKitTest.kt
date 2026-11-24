package com.github.tvbox.osc.mobile.ui.home.rfw

import com.github.tvbox.osc.mobile.data.ListDisplayStyle
import com.github.tvbox.osc.mobile.data.LoadPhase
import org.junit.Assert.assertEquals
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

    @Test
    fun allTemplatesSurviveTmdbArt() {
        val themes = RfwFixtures.themes()
        val failures = ArrayList<String>()
        themes.forEach { (name, source) ->
            val compiled = RfwCompiledTheme.compile(RfwTheme(name, name, true, source))
            if (compiled == null) {
                failures += "$name 解析失败"
                return@forEach
            }
            val state = RfwFixtures.state(hasRecommend = true)
            val art = RfwFixtures.tmdbArt(state)
            listOf(400.0 to 890.0, 890.0 to 400.0, 1280.0 to 800.0).forEach { (w, h) ->
                val label = "$name[${w.toInt()}x${h.toInt()} +TMDB]"
                try {
                    val root = compiled.runtime.render(data = RfwFixtures.data(state, w, h, art, RfwFixtures.tmdbOn))
                    if (root == null) failures += "$label 求值为空"
                } catch (e: Exception) {
                    failures += "$label 求值失败：${e.message}"
                }
            }
        }
        assertTrue("有主题在 TMDB 数据下没跑通：\n" + failures.take(20).joinToString("\n"), failures.isEmpty())
    }

    /** 沉浸光影：横竖屏都用 TMDB 无字横图 + 标题 logo；只有横屏放简介；竖版海报不再上主视觉 */
    @Test
    fun immersiveThemeUsesTmdbArtwork() {
        val name = "沉浸光影-动态取色"
        val compiled = RfwCompiledTheme.compile(RfwTheme(name, name, true, RfwFixtures.theme(name)))
        assertTrue("$name 解析失败", compiled != null)
        val state = RfwFixtures.state(hasRecommend = true)
        val art = RfwFixtures.tmdbArt(state)
        val active = art.getValue(state.recommend.first().id)

        listOf(400.0 to 890.0, 890.0 to 400.0).forEach { (w, h) ->
            val root = compiled!!.runtime.render(data = RfwFixtures.data(state, w, h, art, RfwFixtures.tmdbOn))
            assertTrue("${w.toInt()}x${h.toInt()} 求值为空", root != null)
            val strings = collectStrings(root!!)
            val label = "${w.toInt()}x${h.toInt()}"
            assertTrue("$label 没用上 TMDB 标题 logo", active.logo in strings)
            assertTrue("$label 没用上 TMDB 横图", active.backdrop in strings)
            assertTrue("$label 没显示宣传语副标题", active.tagline in strings)
            assertTrue("$label 不该再出现「今日推荐」占位", "今日推荐" !in strings)
            assertTrue("$label 不该再放竖版海报", active.poster !in strings)
            if (w > h) assertTrue("$label 横屏应当有简介", active.overview in strings)
            else assertTrue("$label 竖屏不放简介", active.overview !in strings)
        }
    }

    /** 只有写到 TMDB 字段的主题才去查素材；第三方主题照着写同样生效 */
    @Test
    fun onlyTmdbAwareThemesTriggerLookup() {
        assertTrue(RfwTmdbFlags.usedBy(RfwFixtures.theme("沉浸光影-动态取色")))
        assertTrue(RfwTmdbFlags.usedBy("widget A = T4Image(url: args.item.titleLogo);"))
        assertTrue(RfwTmdbFlags.usedBy("widget A = switch data.home.tmdb.enabled { true: B(), false: C() };"))
        assertEquals(false, RfwTmdbFlags.usedBy("widget A = T4Image(url: args.item.pic);"))
    }

    @Test
    fun builtinThemesPassLint() {
        val reports = RfwFixtures.themes().map { (name, source) -> name to RfwLint.check(source) }
        reports.forEach { (name, report) ->
            if (!report.ok || report.warnings.isNotEmpty()) {
                println("$name: ${report.summary} -> " + report.issues.take(6).joinToString("; ") { "第${it.line}行 ${it.message}" })
            }
        }
        val bad = reports.filter { !it.second.ok }.map { it.first }
        assertTrue("有内置主题语法检查没过：$bad", bad.isEmpty())
    }

    /** 主题读的是 data.home.tmdb，开关和素材都要在这个位置 */
    @Test
    fun homeDataExposesTmdbSwitches() {
        val off = (RfwFixtures.data(RfwFixtures.state())["home"] as Map<*, *>)["tmdb"] as? Map<*, *>
        assertTrue("home 数据里没有 tmdb 开关", off != null)
        assertEquals(false, off!!["enabled"])

        val state = RfwFixtures.state()
        val on = (RfwFixtures.data(state, art = RfwFixtures.tmdbArt(state), tmdb = RfwFixtures.tmdbOn)["home"] as Map<*, *>)["tmdb"] as Map<*, *>
        assertEquals(true, on["enabled"])
        assertEquals(true, on["integration"])
        assertEquals(true, on["autoScrape"])
        assertEquals(true, on["configured"])
    }

    private fun collectStrings(element: RfwElement): Set<String> {
        val out = sortedSetOf<String>()
        fun walk(node: RfwElement) {
            node.args.values.forEach { value ->
                when (value) {
                    is String -> out += value
                    is RfwElement -> walk(value)
                    is List<*> -> value.forEach { item ->
                        when (item) {
                            is String -> out += item
                            is RfwElement -> walk(item)
                        }
                    }
                }
            }
        }
        walk(element)
        return out
    }

    private fun collectTypes(element: RfwElement): Set<String> {        val out = sortedSetOf<String>()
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
