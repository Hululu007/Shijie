package com.github.tvbox.osc.mobile.shortdrama

import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.onRoot
import androidx.test.platform.app.InstrumentationRegistry
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.mobile.data.shortdrama.*
import com.github.tvbox.osc.mobile.node.NodeJsApiStore
import com.github.tvbox.osc.mobile.node.NodeJsSpiderService
import com.github.tvbox.osc.mobile.node.NodeSpiderRegistry
import com.github.tvbox.osc.mobile.ui.shortdrama.ShortDramaPlayer
import com.github.tvbox.osc.mobile.ui.shortdrama.ShortDramaDetailScreen
import com.github.tvbox.osc.mobile.ui.shortdrama.ShortDramaCommentSheet
import com.github.tvbox.osc.mobile.ui.theme.KoreplayTheme
import com.github.tvbox.osc.mobile.ui.theme.ThemeConfig
import com.github.tvbox.osc.mobile.ui.theme.ThemeMode
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File
import androidx.compose.runtime.*
import xyz.doikki.videoplayer.player.VideoView

class ShortDramaIntegrationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private var previousApi = ""
    private var previousHome = ""
    private var previousNode = ""
    @Before fun saveConfig() {
        previousApi = Hawk.get(HawkConfig.API_URL, "")
        previousHome = Hawk.get(HawkConfig.HOME_API, "")
        previousNode = NodeJsApiStore.activeUrl()
    }
    @After fun restoreConfig() {
        Hawk.put(HawkConfig.API_URL, previousApi)
        Hawk.put(HawkConfig.HOME_API, previousHome)
        if (previousNode.isNotEmpty()) NodeJsApiStore.setActive(previousNode) else NodeJsApiStore.clearActive()
    }
    private fun <T> io(block: suspend () -> T): T = runBlocking(Dispatchers.IO) { block() }

    @Test fun structuredEpisodesAndExtensionSnapshotArePreserved() {
        val json = JSONObject("""{"vod_id":"42","vod_name":"剧","vod_play_from":"legacy","vod_play_url":"wrong${'$'}wrong","vod_play_sources":[{"name":"1080P","episodes":[{"name":"第1集","url":"id|video_5"},{"name":"第2集","url":"id2|video_5"}]}],"vod_detail":{"title":"剧","lazy":true,"celebrities":[{"id":"actor"}]}}""")
        val detail = ShortDramaRepository.parseDetail(json, DramaItem(id = "42", sourceKey = "s", pic = "cover"))
        assertEquals("cover", detail.item.pic)
        assertEquals("s", detail.item.sourceKey)
        assertEquals("1080P", detail.sources.single().name)
        assertEquals("id2|video_5", detail.sources.single().episodes[1].url)
        assertTrue(detail.info!!.getBoolean("lazy"))
        assertEquals("actor", detail.info!!.getJSONArray("celebrities").getJSONObject(0).getString("id"))
    }

    @Test fun assignmentAndPlaybackHistoryAreIsolatedByInterface() {
        val old = previousApi
        val scopeA = "test://drama-a-${System.nanoTime()}"
        val scopeB = "test://drama-b-${System.nanoTime()}"
        val source = com.github.tvbox.osc.bean.SourceBean().apply { key = "drama"; name = "红果"; category = "short_drama" }
        assertTrue(ShortDramaRepository.isAutomatic(source))
        source.category = ""
        source.genre = "shortdrama"
        assertTrue(ShortDramaRepository.isAutomatic(source))
        source.genre = ""
        source.name = "[短]红果"
        assertTrue(ShortDramaRepository.isAutomatic(source))
        source.name = "手动源"
        Hawk.put(HawkConfig.API_URL, scopeA)
        try {
            ShortDramaRepository.setManual(source, true)
            assertTrue(ShortDramaRepository.isManual(source))
            val detail = DramaDetail(DramaItem("42", "测试", sourceKey = source.key), listOf(DramaPlaySource("1080P", listOf(DramaEpisode("一", "a"), DramaEpisode("二", "b")))))
            ShortDramaRepository.saveProgress(detail, 0, 1, 1234, 9000)
            assertEquals(1, ShortDramaRepository.progress(source.key, "42")!!.episodeIndex)
            ShortDramaRepository.recordBrowse(detail.item)
            assertEquals(1234L, ShortDramaRepository.progress(source.key, "42")!!.positionMs)
            Hawk.put(HawkConfig.API_URL, scopeB)
            assertFalse(ShortDramaRepository.isManual(source))
            assertNull(ShortDramaRepository.progress(source.key, "42"))
        } finally {
            Hawk.put(HawkConfig.API_URL, scopeA)
            ShortDramaRepository.clearManual(); ShortDramaRepository.clearHistory(); ShortDramaRepository.clearBrowse()
            Hawk.put(HawkConfig.API_URL, old)
        }
    }

    @Test fun displayLineAndBackendFlagRemainSeparate() {
        for (key in listOf("vodFlags", "vod_flags")) {
            val lines = org.json.JSONArray("""[{"show":"高清线路","flag":"backend_v5","episodes":[{"name":"","url":"a${'$'}b"}]}]""")
            for (value in listOf(lines, lines.toString())) {
                val detail = ShortDramaRepository.parseDetail(JSONObject().put(key, value)
                    .put("vod_play_from", "legacy").put("vod_play_url", "旧${'$'}wrong"), DramaItem(id = "42"))
                assertEquals("高清线路", detail.sources.single().name)
                assertEquals("backend_v5", detail.sources.single().flag)
                assertEquals("a${'$'}b", detail.sources.single().episodes.single().url)
            }
        }
    }

    @Test fun invalidExtensionAndEmptyQualityAreIgnored() {
        val fallback = DramaItem(id = "42")
        assertNull(ShortDramaRepository.parseDetail(JSONObject("""{"vod_detail":{"code":500,"msg":"失败"}}"""), fallback).info)
        assertNotNull(ShortDramaRepository.parseDetail(JSONObject("""{"vod_detail":{"intro":"说明"}}"""), fallback).info)
        val source = com.github.tvbox.osc.bean.SourceBean().apply { key = "test"; type = 4 }
        val play = ShortDramaRepository.parsePlay(JSONObject("""{"url":["坏画质","","1080P","https://example.invalid/video.mp4"],"quality":[{"name":"","url":""}]}"""), source)
        assertEquals("https://example.invalid/video.mp4", play.url)
        assertEquals("1080P", play.qualities.single().name)
        assertEquals("", play.quality)
    }

    /** Explicit opt-in: real package, real Red Fruit data and media decoder, no fake content. */
    @Test fun hongGuoProtocolAndPlayer() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveDrama") == "true")
        val url = "http://124.220.30.35:6688/dist/index.js.md5"
        Hawk.put(HawkConfig.API_URL, url)
        NodeJsApiStore.setActive(url)
        ApiConfig.get().setNodeSpiderFactory { NodeSpiderRegistry.spiderFor(it) }
        io { NodeJsSpiderService.fetchAndMergeSites(context) }
        val source = ShortDramaRepository.sources().firstOrNull { it.name.contains("红果") }
            ?: error("红果未按短剧协议归类: " + ApiConfig.get().sourceBeanList.joinToString { "${it.name}:${it.category}" })
        val home = io { ShortDramaRepository.home(source.key) }
        val category = home.categories.firstOrNull { it.id != "recommend" } ?: error("缺少分类")
        val list = io { ShortDramaRepository.category(source.key, category.id, 1) }
        val item = list.items.firstOrNull { !it.isFolder && it.action.isEmpty() } ?: error("没有可播放剧集")
        val detail = io { ShortDramaRepository.detail(item) }
        assertTrue("缺少分集", detail.sources.first().episodes.size > 1)
        val episode = detail.sources.first().episodes.first()
        val play = io { ShortDramaRepository.play(source.key, detail.sources.first().flag, episode.url) }
        assertTrue(play.url.startsWith("http"))
        assertTrue("红果缺少详情快照", detail.info != null)
        val info = io { ShortDramaRepository.info(source.key, item.id) } ?: error("dramaInfo不可用")
        assertTrue(info.optString("title").isNotBlank())
        val comments = io { ShortDramaRepository.comments(source.key, listOf(item.id, episode.url)) }
        assertTrue(comments.has("list"))
        val reviews = io { ShortDramaRepository.reviews(source.key, item.id) }
        assertTrue(reviews.has("list"))
        val actor = info.optJSONArray("celebrities")?.optJSONObject(0)
        if (actor != null) assertNotNull(io { ShortDramaRepository.actor(source.key, actor) })
        val report = JSONObject().put("source", source.name).put("title", item.name)
            .put("categories", home.categories.size).put("episodes", detail.sources.first().episodes.size)
            .put("lines", detail.sources.size).put("hasDanmaku", play.danmaku.isNotBlank())
            .put("commentCount", comments.optInt("total")).put("reviews", reviews.optInt("total"))
        File(context.cacheDir, "short-drama-live-report.json").writeText(report.toString(2))
        var panel by mutableIntStateOf(0)
        compose.setContent {
            KoreplayTheme(ThemeConfig(mode = ThemeMode.DARK)) {
                ShortDramaPlayer(detail, active = panel == 0, onBack = {}, onDetails = { panel = 1 }, onComments = { _, _ -> panel = 2 })
                if (panel == 1) ShortDramaDetailScreen(detail, onBack = { panel = 0 }, onPlay = {})
                if (panel == 2) ShortDramaCommentSheet(detail, episode, onDismiss = { panel = 0 })
            }
        }
        fun video(view: View): VideoView<*>? {
            if (view is VideoView<*>) return view
            if (view is ViewGroup) for (i in 0 until view.childCount) video(view.getChildAt(i))?.let { return it }
            return null
        }
        fun playing(): Boolean {
            var result = false
            instrumentation.runOnMainSync { result = video(compose.activity.window.decorView)?.currentPosition?.let { it > 500 } == true }
            return result
        }
        val deadline = SystemClock.elapsedRealtime() + 45_000
        while (!playing() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(250)
        assertTrue("实际媒体未开始播放", playing())
        File(context.cacheDir, "short-drama-player.png").outputStream().use { instrumentation.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        compose.onRoot().performTouchInput { swipeUp() }
        SystemClock.sleep(2500)
        // 页面变更后由播放器自身保存当前集进度；退出时也必须保存。
        compose.runOnUiThread { panel = 1 }
        SystemClock.sleep(1500)
        File(context.cacheDir, "short-drama-detail.png").outputStream().use { instrumentation.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        compose.runOnUiThread { panel = 2 }
        SystemClock.sleep(1000)
        File(context.cacheDir, "short-drama-comments.png").outputStream().use { instrumentation.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
}
