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
                                    val root = compiled.runtime.render(data = RfwFixtures.data(state, w, h, compiled = compiled))
                                    // 声明了二级分类页的主题，二级页也要在同样的场景下跑通
                                    val page = if (compiled.runtime.has(CATEGORY_PAGE)) {
                                        compiled.runtime.render(CATEGORY_PAGE, data = RfwFixtures.data(state, w, h, categoryOpen = true, compiled = compiled))
                                            ?: run { failures += "$label 二级分类页求值为空"; null }
                                    } else null
                                    if (root == null) {
                                        failures += "$label 求值为空"
                                    } else {
                                        listOfNotNull(root, page).forEach { tree ->
                                            maxNodes = maxOf(maxNodes, countNodes(tree))
                                            collectTypes(tree).filterNot { it in RfwCatalog.ALL }.forEach { type ->
                                                unknown.getOrPut(type) { sortedSetOf() } += name
                                            }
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
                    val root = compiled.runtime.render(data = RfwFixtures.data(state, w, h, art, RfwFixtures.tmdbOn, compiled = compiled))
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
            val root = compiled!!.runtime.render(data = RfwFixtures.data(state, w, h, art, RfwFixtures.tmdbOn, compiled = compiled))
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

    // ------------------------------------------------------------ 百变 Emby

    private val emby = "百变Emby-多风格分区"

    /** 分区首页：每个分类一行、只预览前 6 部；竖屏主视觉用竖版海报，横屏用横图 */
    @Test
    fun embyHomeSectionsAndHero() {
        val compiled = RfwCompiledTheme.compile(RfwTheme(emby, emby, true, RfwFixtures.theme(emby)))
        assertTrue("$emby 解析失败", compiled != null)
        val state = RfwFixtures.state(hasRecommend = true)
        val art = RfwFixtures.tmdbArt(state)
        val active = art.getValue(state.recommend.first().id)

        val portrait = collectStrings(compiled!!.runtime.render(data = RfwFixtures.data(state, 400.0, 890.0, art, RfwFixtures.tmdbOn, compiled = compiled))!!)
        listOf("剧集", "电影", "动漫", "综艺", "纪录片").forEach { assertTrue("分区缺少 $it", it in portrait) }
        assertTrue("合成的「精选」不该成为分区", "精选" !in portrait)
        assertTrue("分区应当预览第 1 部", "剧集 标题 0" in portrait)
        assertTrue("分区只预览前 6 部", "剧集 标题 5" in portrait && "剧集 标题 6" !in portrait)
        assertTrue("竖屏主视觉应当用 TMDB 竖版海报", active.poster in portrait)
        assertTrue("竖屏主视觉不该用横图", active.backdrop !in portrait)
        assertTrue("竖屏应当有 TMDB 标题 logo", active.logo in portrait)
        assertTrue("竖屏应当有简介", active.overview in portrait)

        val wide = collectStrings(compiled.runtime.render(data = RfwFixtures.data(state, 1280.0, 800.0, art, RfwFixtures.tmdbOn, compiled = compiled))!!)
        assertTrue("横屏主视觉应当用 TMDB 横图", active.backdrop in wide)
        assertTrue("横屏应当有 TMDB 标题 logo", active.logo in wide)

        // 没开 TMDB 时退回站源海报
        val plain = collectStrings(compiled.runtime.render(data = RfwFixtures.data(state, 400.0, 890.0, compiled = compiled))!!)
        assertTrue("没开 TMDB 时用站源海报", state.recommend.first().pic in plain)
    }

    /** 二级分类页：分类页签、筛选组、条目网格；筛选多于 4 组时可以展开 */
    @Test
    fun embyCategoryPage() {
        val compiled = RfwCompiledTheme.compile(RfwTheme(emby, emby, true, RfwFixtures.theme(emby)))!!
        assertTrue("$emby 应当声明 categoryPage", compiled.runtime.has(CATEGORY_PAGE))
        val base = RfwFixtures.state()
        val many = base.copy(
            filters = (1..6).map { n ->
                com.github.tvbox.osc.mobile.data.FilterGroup("g$n", "筛选组$n", listOf(com.github.tvbox.osc.mobile.data.FilterOption("全部", ""), com.github.tvbox.osc.mobile.data.FilterOption("选项$n", "v$n")))
            },
        )
        val store = RfwStateStore()
        fun render() = compiled.runtime.render(CATEGORY_PAGE, data = RfwFixtures.data(many, categoryOpen = true), states = store)!!
        val first = render()
        val strings = collectStrings(first)
        listOf("剧集", "电影", "筛选组1", "筛选组4", "影片 标题 0", "更多筛选").forEach { assertTrue("二级页缺少 $it", it in strings) }
        assertTrue("默认只显示前 4 组筛选", "筛选组5" !in strings)

        val toggle = findEvents(first).first { it.name == RfwRuntime.SET_STATE && (it.arguments["path"] as List<*>) == listOf("more") }
        store.handle(toggle) {}
        val expanded = collectStrings(render())
        assertTrue("展开后应当显示全部筛选组", "筛选组5" in expanded && "筛选组6" in expanded && "少一些" in expanded)
    }

    /** 滚动后点精简条：只是原地展开下拉筛选，不能触发回到顶部 */
    @Test
    fun embyCollapsedBarOpensDropdownInPlace() {
        val compiled = RfwCompiledTheme.compile(RfwTheme(emby, emby, true, RfwFixtures.theme(emby)))!!
        val store = RfwStateStore()
        fun render() = compiled.runtime.render(CATEGORY_PAGE, data = RfwFixtures.data(RfwFixtures.state(), categoryOpen = true), states = store)!!
        fun dropdown(root: RfwElement) = findElements(root).first { it.type == "PeekMorph" }

        val page = render()
        assertEquals(false, dropdown(page).bool("open"))
        val bar = findElements(page).first { it.type == "PeekStickyGrid" }.child("collapsedHeader")!!
        val tap = findElements(bar).mapNotNull { it.event("onTap") }.first()
        val fired = ArrayList<String>()
        store.handle(tap) { fired += it.name }
        assertTrue("点精简条不该触发任何宿主动作（尤其是 scrollToTop）", fired.isEmpty())
        assertEquals(true, dropdown(render()).bool("open"))
        assertTrue("下拉里应当是完整筛选", "收起" in collectStrings(dropdown(render()).child("expanded")!!))
    }

    /** 本地状态 + 原地变形面板：点胶囊展开，面板里的入口先收起面板再执行动作；数字能拼进文字 */
    @Test
    fun embyMorphMenuUsesLocalState() {
        val compiled = RfwCompiledTheme.compile(RfwTheme(emby, emby, true, RfwFixtures.theme(emby)))!!
        val store = RfwStateStore()
        val state = RfwFixtures.state()
        fun render() = compiled.runtime.render(data = RfwFixtures.data(state), states = store)!!
        fun morph(root: RfwElement) = findElements(root).first { it.type == "PeekMorph" }

        val closed = render()
        assertEquals(false, morph(closed).bool("open"))
        assertTrue("不该再用弹窗式抽屉", findElements(closed).none { it.type == "PeekDrawer" })
        val open = findEvents(closed).first { it.name == RfwRuntime.SET_STATE && it.arguments["value"] == true }
        store.handle(open) {}
        val opened = render()
        assertEquals(true, morph(opened).bool("open"))
        assertTrue("面板里应当显示分类数", "5" in collectStrings(morph(opened).child("expanded")!!))

        val fired = ArrayList<String>()
        val pushTile = findEvents(opened).first { e ->
            e.name == RfwRuntime.BATCH && (e.arguments["events"] as List<*>).any { (it as? RfwEvent)?.name == "openPush" }
        }
        store.handle(pushTile) { fired += it.name }
        assertEquals(listOf("openPush"), fired)
        assertEquals(false, morph(render()).bool("open"))
    }

    /** 每套风格都能渲染首页和二级页；底色真的换了；默认是奶油；切换器列出全部风格 */
    @Test
    fun embySkinsAllRender() {
        val compiled = RfwCompiledTheme.compile(RfwTheme(emby, emby, true, RfwFixtures.theme(emby)))!!
        val table = RfwSkins.of(compiled.runtime)
        assertTrue("$emby 应当声明 skins", table != null)
        assertEquals("默认风格应当是奶油", "cream", table!!.order.first())
        assertTrue("至少 6 套风格", table.order.size >= 6)
        val state = RfwFixtures.state()
        val backgrounds = HashSet<Long>()
        table.order.forEach { id ->
            listOf(400.0 to 890.0, 1280.0 to 800.0).forEach { (w, h) ->
                val home = compiled.runtime.render(data = RfwFixtures.data(state, w, h, compiled = compiled, skinId = id))
                assertTrue("$id ${w.toInt()} 首页为空", home != null)
                val page = compiled.runtime.render(CATEGORY_PAGE, data = RfwFixtures.data(state, w, h, categoryOpen = true, compiled = compiled, skinId = id))
                assertTrue("$id ${w.toInt()} 二级页为空", page != null)
                val bg = home!!.args["color"] as? Long
                assertTrue("$id 根节点没拿到底色", bg != null)
                backgrounds += bg!!
            }
        }
        assertTrue("各风格底色应当不同", backgrounds.size >= table.order.size - 1)
        val menu = RfwStateStore()
        val open = findEvents(compiled.runtime.render(data = RfwFixtures.data(state, compiled = compiled), states = menu)!!)
            .first { it.name == RfwRuntime.SET_STATE && it.arguments["value"] == true }
        menu.handle(open) {}
        val opened = compiled.runtime.render(data = RfwFixtures.data(state, compiled = compiled), states = menu)!!
        val ids = findEvents(opened).filter { it.name == "selectSkin" }.map { it.arguments["id"] }.toSet()
        assertEquals("切换器应当列出全部风格", table.order.toSet(), ids)
    }

    /** 流光：底色跟着主视觉取色变，而且始终是浅色 */
    @Test
    fun embyDynamicSkinFollowsPoster() {
        val compiled = RfwCompiledTheme.compile(RfwTheme(emby, emby, true, RfwFixtures.theme(emby)))!!
        val table = RfwSkins.of(compiled.runtime)!!
        val red = RfwSkins.resolve(table, "glow", listOf(0xFFB0302AL, 0xFF401010L, 0xFF100606L, 0xFFF0A0A0L)).skin
        val blue = RfwSkins.resolve(table, "glow", listOf(0xFF2A50B0L, 0xFF101840L, 0xFF060810L, 0xFFA0B8F0L)).skin
        val redBg = red["bg"] as Long
        val blueBg = blue["bg"] as Long
        assertTrue("不同海报应当得到不同底色", redBg != blueBg)
        assertTrue("流光底色应当是浅色", RfwSkins.luminance(redBg) > 0.6 && RfwSkins.luminance(blueBg) > 0.6)
        assertTrue("偏红海报的底色应当偏红", ((redBg shr 16) and 0xFF) > (redBg and 0xFF))
        assertTrue("偏蓝海报的底色应当偏蓝", (blueBg and 0xFF) > ((blueBg shr 16) and 0xFF))
        val ink = red["ink"] as Long
        assertTrue("正文和底色对比度要够", (RfwSkins.luminance(redBg) + 0.05) / (RfwSkins.luminance(ink) + 0.05) > 7.0)
    }

    /** 所有内置主题都有接口入口（长按由壳子自动补成强制刷新） */
    @Test
    fun everyThemeHasApiEntry() {
        val missing = RfwFixtures.themes().filterValues { src ->
            !src.contains("\"showApiConfigPicker\"") && !src.contains("\"showNativeAppBar\"") && !src.contains("\"refreshApi\"")
        }.keys
        assertTrue("这些主题没有接口入口：$missing", missing.isEmpty())
    }

    /** 二级页在顶部下拉刷新当前分类 */
    @Test
    fun embyCategoryPullToRefresh() {
        val compiled = RfwCompiledTheme.compile(RfwTheme(emby, emby, true, RfwFixtures.theme(emby)))!!
        val page = compiled.runtime.render(CATEGORY_PAGE, data = RfwFixtures.data(RfwFixtures.state(), categoryOpen = true, compiled = compiled))!!
        val grid = findElements(page).first { it.type == "PeekStickyGrid" }
        assertEquals("refresh", grid.event("onRefresh")?.name)
        assertEquals(false, grid.bool("refreshing"))
    }

    /** 开发文档里的完整示例主题必须能直接用：解析、语法检查无错误、横竖屏都能渲染 */
    @Test
    fun docExamplesRender() {
        val doc = listOf(java.io.File("../docs/首页DIY主题开发文档.md"), java.io.File("docs/首页DIY主题开发文档.md"))
            .first { it.isFile }.readText()
        val blocks = Regex("```rfwtxt\\n(.*?)```", RegexOption.DOT_MATCHES_ALL).findAll(doc)
            .map { it.groupValues[1] }
            .filter { it.startsWith("// ") && it.contains("widget root") }
            .toList()
        assertTrue("文档里应当至少有 2 个完整示例", blocks.size >= 2)
        blocks.forEachIndexed { n, source ->
            val label = "文档示例 ${n + 1}（${source.lineSequence().first().take(24)}）"
            val report = RfwLint.check(source)
            assertTrue("$label 语法检查没过：" + report.issues.filter { it.level == RfwLint.Level.Error }.joinToString { "第${it.line}行 ${it.message}" }, report.ok)
            val compiled = RfwCompiledTheme.compile(RfwTheme("doc$n", "doc$n", false, source))
            assertTrue("$label 解析失败", compiled != null)
            val state = RfwFixtures.state()
            listOf(400.0 to 890.0, 1280.0 to 800.0).forEach { (w, h) ->
                assertTrue("$label ${w.toInt()} 首页为空", compiled!!.runtime.render(data = RfwFixtures.data(state, w, h, compiled = compiled)) != null)
                if (compiled.runtime.has(CATEGORY_PAGE)) {
                    assertTrue("$label ${w.toInt()} 二级页为空", compiled.runtime.render(CATEGORY_PAGE, data = RfwFixtures.data(state, w, h, categoryOpen = true, compiled = compiled)) != null)
                }
            }
            val warnings = report.issues.filter { it.level == RfwLint.Level.Warning }
            assertTrue("$label 有语法警告：" + warnings.joinToString { "第${it.line}行 ${it.message}" }, warnings.isEmpty())
        }
    }

    private fun findElements(root: RfwElement): List<RfwElement> {
        val out = ArrayList<RfwElement>()
        fun walk(node: RfwElement) {
            out += node
            node.args.values.forEach { value ->
                when (value) {
                    is RfwElement -> walk(value)
                    is List<*> -> value.filterIsInstance<RfwElement>().forEach(::walk)
                }
            }
        }
        walk(root)
        return out
    }

    private fun findEvents(root: RfwElement): List<RfwEvent> =
        findElements(root).flatMap { it.args.values.filterIsInstance<RfwEvent>() }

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
