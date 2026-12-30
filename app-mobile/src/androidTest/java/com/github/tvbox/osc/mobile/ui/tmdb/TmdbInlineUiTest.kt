package com.github.tvbox.osc.mobile.ui.tmdb

import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isDisplayed
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.tvbox.osc.mobile.data.LibraryViewModel
import com.github.tvbox.osc.mobile.ui.library.HistoryScreen
import kotlinx.coroutines.launch
import androidx.test.platform.app.InstrumentationRegistry
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.VodInfo
import com.github.tvbox.osc.cache.RoomDataManger
import com.github.tvbox.osc.mobile.data.Episode
import com.github.tvbox.osc.mobile.data.HistoryItem
import com.github.tvbox.osc.mobile.data.PlaySource
import androidx.compose.ui.platform.LocalContext
import com.github.tvbox.osc.mobile.ui.inlineResumeRoute
import com.github.tvbox.osc.mobile.ui.player.BackgroundPlaybackService
import com.github.tvbox.osc.mobile.ui.player.GlobalPlayerSession
import com.github.tvbox.osc.mobile.ui.player.PlayerSession
import com.github.tvbox.osc.mobile.ui.player.PlaybackPrefs
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.TmdbDetailWithPlay
import com.github.tvbox.osc.mobile.ui.TmdbRoute
import com.github.tvbox.osc.mobile.ui.theme.ShijieTheme
import com.github.tvbox.osc.mobile.ui.theme.ThemeConfig
import com.github.tvbox.osc.mobile.ui.theme.UiStyle
import com.github.tvbox.osc.viewmodel.SourceViewModel
import com.orhanobut.hawk.Hawk
import dev.chrisbanes.haze.rememberHazeState
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Exercises the real parent/child composition and source parser without playback or TMDB networking. */
class TmdbInlineUiTest {
    @get:Rule val compose = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val store = ViewModelStore()
    private val owner = object : ViewModelStoreOwner {
        override val viewModelStore = store
    }
    private val route = mutableStateOf<TmdbRoute.Detail?>(null)
    private val appearance = mutableStateOf(UiStyle.CLASSIC)
    private val episodeButton = hasText("选集") or hasContentDescription("选集")
    private val previousSettings = mutableMapOf<String, Boolean?>()
    private lateinit var server: FixtureServer
    private lateinit var sources: MutableMap<String, SourceBean>
    private lateinit var sourceA: String
    private lateinit var sourceB: String
    private var contentShown = false

    @Before fun setUp() {
        server = FixtureServer()
        sourceA = "tmdb-inline-ui-a-${server.port}"
        sourceB = "tmdb-inline-ui-b-${server.port}"
        main {
            listOf("tmdbIntegrationEnabled", "tmdbDisableDetailJump", "tmdbInlinePlaybackStyle2Enabled")
                .forEach { previousSettings[it] = Hawk.get<Boolean?>(it, null) }
            TmdbStore.integrationEnabled = true
            TmdbStore.inlinePlaybackEnabled = true
            // These assertions exercise the native detail page and its Compose semantics.
            // Style two has a separate native layout and its own acceptance suite.
            TmdbStore.style2Enabled = false
            val field = ApiConfig::class.java.getDeclaredField("sourceBeanList").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            sources = field.get(ApiConfig.get()) as MutableMap<String, SourceBean>
            listOf(sourceA to "/a", sourceB to "/b").forEach { (sourceKey, path) ->
                sources[sourceKey] = SourceBean().apply {
                    key = sourceKey
                    name = "TMDB UI fixture $path"
                    type = 4
                    api = "http://127.0.0.1:${server.port}$path"
                    ext = ""
                }
            }
        }
    }

    @After fun tearDown() {
        // Dispose the real player session and effects before clearing their ViewModels/settings.
        if (contentShown) {
            main { route.value = null }
            compose.waitForIdle()
        }
        main {
            store.clear()
            if (::sources.isInitialized) {
                sources.remove(sourceA)
                sources.remove(sourceB)
                SourceViewModel.clearSortCache(sourceA)
                SourceViewModel.clearSortCache(sourceB)
            }
            previousSettings.forEach { (key, value) ->
                if (value == null) Hawk.delete(key) else Hawk.put(key, value)
            }
        }
        if (::server.isInitialized) server.close()
    }

    @Test fun historyResumesTheRecordedLineEpisodeAndPositionOnTheInlinePlayer() {
        val tvId = kotlin.random.Random.nextInt(1_000_000_000, Int.MAX_VALUE)
        val info = VodInfo().apply {
            sourceKey = sourceA; id = "resume-$tvId"; name = "历史续播测试"
            playFlag = "备用线"; playIndex = 0; watchedEpisodeName = "第18集"
            playPosition = 12_000; totalDuration = 30_000
        }
        // Keep the history carousel on this fixture even if earlier playback tests left other records.
        val apiKey = com.github.tvbox.osc.util.HawkConfig.API_URL
        val oldApi = Hawk.get<String?>(apiKey, null)
        val api = "local-history-$tvId"
        Hawk.put(apiKey, api)
        RoomDataManger.insertVodRecord(api, sourceA, info)
        val history = HistoryItem(api, RoomDataManger.getVodInfo(api, sourceA, info.id), 0, null)
        val clip = java.io.File(instrumentation.targetContext.cacheDir, "resume-$tvId.mp4")
        val requests = java.util.concurrent.CopyOnWriteArrayList<Pair<String?, String>>()
        val oldToken = TmdbStore.accessToken
        val oldProxy = TmdbStore.apiProxy
        val flags = listOf("mobile_bg_play", "mobile_resume_progress", "mobile_auto_fullscreen", "mobile_auto_play")
            .associateWith { Hawk.get<Boolean?>(it, null) }
        val detail = server.enqueue("/a", info.id, JSONObject().put("list", JSONArray().put(JSONObject()
            .put("vod_id", info.id).put("vod_name", info.name).put("vod_play_from", "主线\$\$\$备用线")
            .put("vod_play_url", "第1集\$a1\$\$\$" + (1..24).joinToString("#") { "第${it}集\$b$it" }))).toString())
        try {
            TmdbStore.accessToken = "local-history-fixture"
            TmdbStore.apiProxy = "http://127.0.0.1:${server.port}"
            TmdbStore.saveMatch(sourceA, info.id, TmdbStore.SavedMatch(tvId, false, info.name, null, null))
            TmdbStore.inlinePlaybackEnabled = false
            assertNull(kotlinx.coroutines.runBlocking { history.inlineResumeRoute(history.vodItem) })
            TmdbStore.inlinePlaybackEnabled = true
            val otherApi = history.copy(historyApi = "$api/other")
            assertNull(kotlinx.coroutines.runBlocking { otherApi.inlineResumeRoute(history.vodItem) })
            val entry = checkNotNull(kotlinx.coroutines.runBlocking { history.inlineResumeRoute(history.vodItem) })
            assertEquals(tvId, entry.tmdbId)
            Hawk.put("mobile_bg_play", true)
            Hawk.put("mobile_resume_progress", true)
            Hawk.put("mobile_auto_fullscreen", false)
            Hawk.put("mobile_auto_play", false)
            instrumentation.context.assets.open("drama-preload-test.mp4").use { input -> clip.outputStream().use(input::copyTo) }
            server.respond = { uri ->
                val play = uri.getQueryParameter("play")
                when {
                    uri.path == "/a" && play == null -> null // Hold the source response until the page is mounted.
                    play != null -> {
                        requests += uri.getQueryParameter("flag") to play
                        JSONObject().put("parse", 0).put("url", clip.toURI().toString()).toString()
                    }
                    uri.path == "/3/tv/$tvId" -> JSONObject().put("id", tvId).put("name", info.name)
                        .put("seasons", JSONArray().put(JSONObject().put("season_number", 1).put("episode_count", 24))).toString()
                    uri.path == "/3/tv/$tvId/season/1" -> JSONObject().put("season_number", 1).put("episodes",
                        JSONArray((1..24).map { JSONObject().put("id", it).put("episode_number", it).put("name", "分集 $it") })).toString()
                    else -> "{}"
                }
            }
            val vm = prepareUnboundViewModel(entry)
            lateinit var back: () -> Unit
            show(null) {
                val scope = rememberCoroutineScope()
                val dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
                back = dispatcher::onBackPressed
                BackHandler(enabled = route.value != null) { route.value = null }
                HistoryScreen(vm = viewModel<LibraryViewModel>(), onBack = {}, onOpenHistory = { tapped ->
                    scope.launch { route.value = tapped.inlineResumeRoute(tapped.vodItem) }
                })
            }
            val continueButton = hasText("继续播放")
            compose.waitUntil(8_000) { compose.onAllNodes(continueButton).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(continueButton).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            compose.waitUntil(8_000) { route.value?.vodRef?.vodId == info.id }
            compose.waitForIdle()
            detail.awaitStarted()
            assertTrue(requests.isEmpty())
            detail.release()
            val playerField = BackgroundPlaybackService::class.java.getDeclaredField("player").apply { isAccessible = true }
            compose.waitUntil(15_000) {
                val player = playerField.get(null) as? PlayerSession
                player?.playing == true && player.position >= info.playPosition
            }
            compose.onNodeWithTag("playerInline").assertIsDisplayed()
            assertEquals(info.playPosition, vm.lastInlineRequest?.startPositionMs)
            assertEquals(1, vm.inline.value.sourceIndex)
            assertEquals(17, vm.inline.value.episodeIndex) // The source reordered the saved episode.
            assertEquals(listOf("备用线" to "b18"), requests.toList())
            // Only scroll the outer detail page. The horizontal row must reveal the playing card itself.
            val shelf = compose.onNodeWithTag("tmdbPreviewEpisodes")
            compose.waitUntil(8_000) { compose.onAllNodes(hasTestTag("tmdbPreviewEpisodes")).fetchSemanticsNodes().isNotEmpty() }
            shelf.performScrollTo()
            compose.onNodeWithTag("tmdbPreview-1-18").assertIsDisplayed()
            val openedRoute = checkNotNull(route.value)
            compose.runOnIdle { back() }
            compose.runOnIdle { assertNull(route.value) }
            compose.onNode(continueButton).assertExists()
            compose.onNodeWithTag("playerInline").assertDoesNotExist()
            compose.runOnIdle { route.value = openedRoute }
            compose.waitForIdle()
            assertEquals(listOf("备用线" to "b18"), requests.toList())
        } finally {
            detail.release()
            if (contentShown) { main { route.value = null }; compose.waitForIdle() }
            TmdbStore.deleteSavedMatch(sourceA, info.id)
            TmdbStore.accessToken = oldToken
            TmdbStore.apiProxy = oldProxy
            flags.forEach { (key, value) -> if (value == null) Hawk.delete(key) else Hawk.put(key, value) }
            RoomDataManger.deleteVodRecord(sourceA, info)
            if (oldApi == null) Hawk.delete(apiKey) else Hawk.put(apiKey, oldApi)
            clip.delete()
        }
    }

    @Test fun legacyReverseOrderResumesOnlyOnAnIdentifiableEpisode() {
        val source = PlaySource("高清", listOf(Episode("开场", "a"), Episode("结局", "b")))
        val info = VodInfo().apply { playFlag = source.flag; playIndex = 0; reverseSort = true }
        assertEquals(0 to 1, HistoryResume("", info).target(listOf(source)))
        info.playFlag = "失效线路"
        assertNull(HistoryResume("", info).target(listOf(source)))
        info.playFlag = source.flag
        info.watchedEpisodeName = "已删除的集"
        assertNull(HistoryResume("", info).target(listOf(source)))
    }

    @Test fun asynchronouslyLoadedEpisodesAppearWithoutPressingPlay() {
        val detail = server.enqueue("/a", "a", payload("a", "A"))
        val first = detailRoute(sourceA, "a")
        val vm = prepareUnboundViewModel(first)
        show(first)

        detail.awaitStarted()
        compose.onNode(episodeButton).assertDoesNotExist()
        detail.release()
        awaitLoaded(vm, "A")

        // Assert insertion before scrolling: no interaction may cause the asynchronous
        // parent update. The button can sit below the hero on the current window size.
        compose.onNode(episodeButton).assertExists()
        revealOnDetail(compose.onNode(episodeButton), episodeButton).assertIsDisplayed().performClick()
        awaitDisplayed(compose.onNodeWithText("A-main"))
        compose.onNodeWithText("A-main-opening").assertIsDisplayed()
    }

    @Test fun switchingSourceOnSameTmdbClosesOldSheetAndShowsNewEpisodes() {
        val firstDetail = server.enqueue("/a", "a", payload("a", "A"))
        val nextDetail = server.enqueue("/b", "b", payload("b", "B"))
        val first = detailRoute(sourceA, "a")
        val next = detailRoute(sourceB, "b")
        val firstVm = prepareUnboundViewModel(first)
        val nextVm = prepareUnboundViewModel(next)
        show(first)
        firstDetail.awaitStarted()
        firstDetail.release()
        awaitLoaded(firstVm, "A")
        revealOnDetail(compose.onNode(episodeButton), episodeButton).assertIsDisplayed().performClick()
        awaitDisplayed(compose.onNodeWithText("A-main"))

        compose.runOnIdle { route.value = next }
        // Advance the pending recomposition/effects before blocking on the HTTP worker.
        compose.waitForIdle()
        nextDetail.awaitStarted()
        compose.onNodeWithText("A-main").assertDoesNotExist()
        compose.onNodeWithText("A-main-opening").assertDoesNotExist()
        compose.onNode(episodeButton).assertDoesNotExist()

        nextDetail.release()
        awaitLoaded(nextVm, "B")
        compose.onNode(episodeButton).assertExists()
        revealOnDetail(compose.onNode(episodeButton), episodeButton).assertIsDisplayed().performClick()
        awaitDisplayed(compose.onNodeWithText("B-main"))
        compose.onNodeWithText("B-main-opening").assertIsDisplayed()
        compose.onNodeWithText("A-main").assertDoesNotExist()
        compose.onNodeWithText("A-main-opening").assertDoesNotExist()
    }

    @Test fun previewSelectsTheRealLineAndPlaysItsOriginalEpisode() {
        val tvId = kotlin.random.Random.nextInt(1_000_000_000, Int.MAX_VALUE)
        val oldToken = TmdbStore.accessToken
        val oldProxy = TmdbStore.apiProxy
        val oldBg = Hawk.get<Boolean?>("mobile_bg_play", null)
        val oldFull = Hawk.get<Boolean?>("mobile_auto_fullscreen", null)
        val oldOrientation = Hawk.get<String?>("mobile_fullscreen_orientation", null)
        val oldPanelMode = Hawk.get<String?>("playerEpisodePanelDisplayMode", null)
        val clip = java.io.File(instrumentation.targetContext.cacheDir, "preview-$tvId.mp4")
        val requests = java.util.concurrent.CopyOnWriteArrayList<Pair<String?, String>>()
        val pendingB = CountDownLatch(1)
        val releaseB = CountDownLatch(1)
        val fixture = detailRoute(sourceA, "show").copy(tmdbId = tvId)
        fun card(n: Int): androidx.compose.ui.test.SemanticsNodeInteraction {
            val row = hasTestTag("tmdbPreviewEpisodes")
            compose.waitUntil(8_000) { compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(row).performScrollToIndex(n - 1)
            return revealOnDetail(compose.onNodeWithTag("tmdbPreview-1-$n"), row)
        }
        fun playable(n: Int) {
            card(n)
            compose.waitUntil(8_000) { compose.onAllNodes(hasTestTag("tmdbPreview-1-$n") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        }
        fun switchTo(label: String) {
            val selector = revealOnDetail(compose.onNodeWithTag("tmdbPreviewSource"), hasTestTag("tmdbPreviewSource"))
            selector.performClick()
            compose.waitUntil(3_000) { compose.onAllNodes(hasText(label)).fetchSemanticsNodes().isNotEmpty() }
            awaitVisibleNode(hasText(label)).performClick()
        }
        try {
            TmdbStore.accessToken = "local-preview-fixture"
            TmdbStore.apiProxy = "http://127.0.0.1:${server.port}"
            Hawk.put("mobile_bg_play", true)
            Hawk.put("mobile_auto_fullscreen", false)
            val portrait = instrumentation.targetContext.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
            Hawk.put("mobile_fullscreen_orientation", if (portrait) "PORTRAIT" else "LANDSCAPE")
            Hawk.delete("playerEpisodePanelDisplayMode")
            instrumentation.context.assets.open("drama-preload-test.mp4").use { input -> clip.outputStream().use(input::copyTo) }
            server.respond = { uri ->
                val play = uri.getQueryParameter("play")
                when {
                    uri.path == "/3/tv/$tvId" -> """{"id":$tvId,"name":"预览测试","seasons":[{"name":"第 1 季","season_number":1,"episode_count":3}]}"""
                    uri.path == "/3/tv/$tvId/season/1" -> """{"name":"第 1 季","season_number":1,"episodes":[{"id":1,"episode_number":1,"name":"开场"},{"id":2,"episode_number":2,"name":"重逢"},{"id":3,"episode_number":3,"name":"结局","overview":"第三集的 TMDB 简介"}]}"""
                    uri.path == "/a" && play != null -> {
                        requests += uri.getQueryParameter("flag") to play
                        if (play == "b1") {
                            pendingB.countDown()
                            releaseB.await(10, TimeUnit.SECONDS)
                        }
                        JSONObject().put("parse", 0).put("url", clip.toURI().toString()).toString()
                    }
                    uri.path == "/a" -> {
                        val video = JSONObject().put("vod_id", "show").put("vod_name", "预览测试").put("vod_play_from", "蓝光HDR\$\$\$高清720P")
                            .put("vod_play_url", "【3】结局\$a3#【1】开场\$a1\$\$\$【2】重逢\$b2#【1】开场\$b1")
                        JSONObject().put("list", JSONArray().put(video)).toString()
                    }
                    else -> "{}"
                }
            }
            val vm = prepareUnboundViewModel(fixture)
            show(fixture)
            playable(1)
            card(2).assertIsNotEnabled()
            switchTo("高清720P")
            playable(2)
            assertTrue(requests.isEmpty())
            card(2).performClick()
            compose.waitUntil(8_000) { vm.lastInlineRequest?.title?.endsWith("【2】重逢") == true }
            compose.waitUntil(8_000) {
                val player = com.github.tvbox.osc.mobile.ui.player.BackgroundPlaybackService::class.java
                    .getDeclaredField("player").apply { isAccessible = true }.get(null) as? com.github.tvbox.osc.mobile.ui.player.PlayerSession
                player?.playing == true && player.position > 0L
            }
            switchTo("蓝光HDR")
            playable(1)
            card(2).assertIsNotEnabled()
            assertEquals(listOf("高清720P" to "b2"), requests.toList())
            card(1).performClick()
            compose.waitUntil(8_000) { vm.lastInlineRequest?.title?.endsWith("【1】开场") == true }
            assertEquals(1, vm.inline.value.episodeIndex)
            assertEquals(listOf("高清720P" to "b2", "蓝光HDR" to "a1"), requests.toList())
            switchTo("高清720P")
            playable(1)
            card(1).performClick()
            assertTrue(pendingB.await(5, TimeUnit.SECONDS))
            // Selecting another line while B is resolving must not commit B's selection or affect A's playback.
            switchTo("蓝光HDR")
            releaseB.countDown()
            playable(1)
            card(1).performClick()
            compose.waitUntil(8_000) { requests.count { it.second == "a1" } == 2 && vm.lastInlineRequest?.title?.endsWith("【1】开场") == true }
            assertEquals(0, vm.inline.value.sourceIndex)
            assertEquals(1, vm.inline.value.episodeIndex)

            // Browsing B's previews leaves A playing. Open the player's own episode menu, then change lines in it.
            switchTo("高清720P")
            playable(2)
            val inPanel = hasAnyAncestor(hasTestTag("playerEpisodePanel"))
            fun awaitPanelText(text: String) {
                awaitDisplayed(compose.onNodeWithTag("playerEpisodePanel", useUnmergedTree = true))
                awaitVisibleNode(hasText(text) and inPanel, useUnmergedTree = true)
            }
            revealOnDetail(compose.onNode(episodeButton), episodeButton).performClick()
            awaitPanelText("第3集 · 结局")
            awaitPanelText("第三集的 TMDB 简介")
            compose.onNode(hasContentDescription("关闭") and inPanel, useUnmergedTree = true).performClick()
            compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("playerEpisodePanel"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
            tapPlayerControl("playerInline", "进入全屏")
            tapPlayerControl("playerFullscreen", "选集")
            awaitPanelText("第3集 · 结局")
            awaitPanelText("第三集的 TMDB 简介")
            compose.onNode(hasText("第2集 · 重逢") and inPanel, useUnmergedTree = true).assertDoesNotExist()
            awaitVisibleNode(hasText("高清720P") and inPanel, useUnmergedTree = true).performClick()
            awaitPanelText("第2集 · 重逢")
            compose.onNode(hasText("第3集 · 结局") and inPanel, useUnmergedTree = true).assertDoesNotExist()
        } finally {
            releaseB.countDown()
            main { route.value = null }
            compose.waitForIdle()
            server.respond = null
            TmdbStore.accessToken = oldToken
            TmdbStore.apiProxy = oldProxy
            if (oldBg == null) Hawk.delete("mobile_bg_play") else Hawk.put("mobile_bg_play", oldBg)
            if (oldFull == null) Hawk.delete("mobile_auto_fullscreen") else Hawk.put("mobile_auto_fullscreen", oldFull)
            if (oldOrientation == null) Hawk.delete("mobile_fullscreen_orientation") else Hawk.put("mobile_fullscreen_orientation", oldOrientation)
            if (oldPanelMode == null) Hawk.delete("playerEpisodePanelDisplayMode") else Hawk.put("playerEpisodePanelDisplayMode", oldPanelMode)
            com.github.tvbox.osc.cache.RoomDataManger.deleteVodRecord(sourceA, com.github.tvbox.osc.bean.VodInfo().apply { id = "show" })
            clip.delete()
        }
    }

    @Test fun changingSeasonWhileTheFirstSeasonRequestIsPendingKeepsTheLatestPreview() {
        val tvId = kotlin.random.Random.nextInt(1_000_000_000, Int.MAX_VALUE)
        val oldToken = TmdbStore.accessToken
        val oldProxy = TmdbStore.apiProxy
        val savedSeasons = Hawk.get<String?>("tmdbDetailSelectedSeasons", null)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        try {
            TmdbStore.accessToken = "local-preview-fixture"
            TmdbStore.apiProxy = "http://127.0.0.1:${server.port}"
            server.respond = { uri ->
                when (uri.path) {
                    "/3/tv/$tvId" -> """{"id":$tvId,"name":"测试剧","seasons":[{"name":"第一季","season_number":1,"episode_count":1},{"name":"第二季","season_number":2,"episode_count":1}]}"""
                    "/3/tv/$tvId/season/2" -> {
                        started.countDown()
                        release.await(12, TimeUnit.SECONDS)
                        """{"season_number":2,"name":"第二季","episodes":[{"id":20,"episode_number":1,"name":"第二季开场"}]}"""
                    }
                    "/3/tv/$tvId/season/1" -> """{"season_number":1,"name":"第一季","episodes":[{"id":10,"episode_number":1,"name":"第一季开场"}]}"""
                    "/a" -> payload("show", "测试剧第一季")
                    else -> "{}"
                }
            }
            val first = detailRoute(sourceA, "show").copy(tmdbId = tvId)
            val vm = prepareUnboundViewModel(first)
            show(first)
            assertTrue(started.await(8, TimeUnit.SECONDS))
            val seasonPicker = hasContentDescription("选择季")
            compose.waitUntil(8_000) { compose.onAllNodes(seasonPicker).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(seasonPicker).performScrollTo().performClick()
            compose.onNodeWithText("第一季").performScrollTo().performClick()
            compose.waitUntil(8_000) { vm.state.value.featuredSeason?.seasonNumber == 1 }
            release.countDown()
            kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeout(8_000) {
                com.github.tvbox.osc.mobile.tmdb.TmdbApi.getTvSeasonDetail(tvId, 2)
            } }
            compose.waitForIdle()
            assertEquals(1, vm.state.value.featuredSeason?.seasonNumber)
            compose.onNodeWithTag("tmdbPreview-1-1").assertExists()
            compose.onNodeWithTag("tmdbPreview-2-1").assertDoesNotExist()
        } finally {
            release.countDown()
            main { route.value = null }
            compose.waitForIdle()
            server.respond = null
            TmdbStore.accessToken = oldToken
            TmdbStore.apiProxy = oldProxy
            if (savedSeasons == null) Hawk.delete("tmdbDetailSelectedSeasons") else Hawk.put("tmdbDetailSelectedSeasons", savedSeasons)
        }
    }

    @Test fun inlinePlayerSettingsAndEpisodesFollowTheSelectedStyle() {
        val fixture = detailRoute(sourceA, "panel-style")
        val vm = prepareUnboundViewModel(fixture)
        val clip = java.io.File.createTempFile("panel-style", ".mp4", instrumentation.targetContext.cacheDir)
        val originalStyle = PlaybackPrefs.controlStyle
        val orientationKey = "mobile_fullscreen_orientation"
        val originalOrientation = Hawk.get<String?>(orientationKey, null)
        val fullscreenKey = "mobile_auto_fullscreen"
        previousSettings[fullscreenKey] = Hawk.get<Boolean?>(fullscreenKey, null)
        fun awaitText(text: String) { awaitVisibleNode(hasText(text)) }
        val inPanel = hasAnyAncestor(hasTestTag("playerEpisodePanel"))
        fun awaitEpisodeHeading(text: String) {
            awaitDisplayed(compose.onNodeWithTag("playerEpisodePanel", useUnmergedTree = true))
            awaitVisibleNode(hasText(text) and inPanel, useUnmergedTree = true)
        }
        fun closeSettings() {
            compose.onNode(hasContentDescription("关闭")).performClick()
            compose.waitUntil(5_000) { compose.onAllNodes(hasText("更多设置")).fetchSemanticsNodes().isEmpty() }
            compose.waitForIdle()
        }
        try {
            instrumentation.context.assets.open("drama-preload-test.mp4").use { input -> clip.outputStream().use(input::copyTo) }
            server.respond = { uri ->
                if (uri.getQueryParameter("play") != null) JSONObject().put("parse", 0).put("url", clip.toURI().toString()).toString()
                else JSONObject().put("list", JSONArray().put(JSONObject().put("vod_id", "panel-style")
                    .put("vod_name", "Style").put("vod_play_from", "本地")
                    .put("vod_play_url", "Style-main-opening\$" + clip.toURI()))).toString()
            }
            main {
                appearance.value = UiStyle.MODERN
                PlaybackPrefs.controlStyle = PlaybackPrefs.STYLE_CLASSIC
                Hawk.put(fullscreenKey, false)
                // ComponentActivity does not retain the rule's setContent across rotation.
                // Fullscreen behavior is exercised without changing this fixture's orientation.
                val portrait = instrumentation.targetContext.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
                Hawk.put(orientationKey, if (portrait) "PORTRAIT" else "LANDSCAPE")
            }
            show(fixture)
            awaitLoaded(vm, "Style")
            compose.onNode(episodeButton).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            awaitEpisodeHeading("合集")
            compose.onNodeWithText("Style-main-opening").performClick()
            tapPlayerControl("playerInline", "高级设置")
            awaitText("迷你进度条")
            compose.runOnIdle { appearance.value = UiStyle.CLASSIC }
            awaitText("迷你进度条展示")
            compose.onNodeWithText("控件样式").performScrollTo().performClick()
            awaitText("切换后即时生效")
            compose.onNodeWithText("影院").performClick()
            awaitText("迷你进度条")
            assertEquals(PlaybackPrefs.STYLE_CINEMA, PlaybackPrefs.controlStyle)
            closeSettings()
            tapPlayerControl("playerInline", "更多")
            // The inline cinema menu scrolls when its 16:9 host cannot fit every entry.
            compose.onNodeWithText("播放设置").performScrollTo().assertIsDisplayed().performClick()
            awaitText("迷你进度条")
            closeSettings()
            tapPlayerControl("playerInline", "进入全屏")
            tapPlayerControl("playerFullscreen", "选集")
            awaitEpisodeHeading("选集")
            compose.onNode(hasText("合集") and inPanel, useUnmergedTree = true).assertDoesNotExist()
        } finally {
            main { route.value = null }
            if (contentShown) compose.waitForIdle()
            main { PlaybackPrefs.controlStyle = originalStyle }
            if (originalOrientation == null) Hawk.delete(orientationKey) else Hawk.put(orientationKey, originalOrientation)
            clip.delete()
        }
    }

    private fun tapPlayerControl(host: String, label: String) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(host)).fetchSemanticsNodes().isNotEmpty() }
        val button = hasContentDescription(label) and hasAnyAncestor(hasTestTag(host))
        if (compose.onAllNodes(button).fetchSemanticsNodes().isEmpty()) {
            compose.onNodeWithTag(host).performTouchInput { click(androidx.compose.ui.geometry.Offset(width * .35f, height * .4f)) }
        }
        compose.waitUntil(5_000) { compose.onAllNodes(button).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(button).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun awaitDisplayed(target: SemanticsNodeInteraction) {
        // The real sheet first mounts in LaunchedEffect, then completes its entrance animation.
        compose.waitUntil(5_000) { target.isDisplayed() }
        target.assertIsDisplayed()
    }

    private fun awaitVisibleNode(matcher: SemanticsMatcher, useUnmergedTree: Boolean = false): SemanticsNodeInteraction {
        compose.waitUntil(5_000) { compose.onAllNodes(matcher, useUnmergedTree).fetchSemanticsNodes().isNotEmpty() }
        val target = compose.onNode(matcher, useUnmergedTree)
        val scrollable = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) or
            SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)
        // An episode grid initially follows the playing item. Metadata can be composed
        // outside its viewport, and settings can retain their previous scroll position.
        if (compose.onAllNodes(matcher and hasAnyAncestor(scrollable), useUnmergedTree).fetchSemanticsNodes().isNotEmpty()) {
            target.performScrollTo()
        }
        awaitDisplayed(target)
        return target
    }

    private fun revealOnDetail(target: SemanticsNodeInteraction, descendant: SemanticsMatcher): SemanticsNodeInteraction {
        target.performScrollTo()
        val page = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(descendant))
        repeat(8) {
            val viewport = page.fetchSemanticsNode().boundsInRoot
            val node = target.fetchSemanticsNode()
            val centerX = node.positionInRoot.x + node.size.width / 2f
            val centerY = node.positionInRoot.y + node.size.height / 2f
            val players = compose.onAllNodes(hasTestTag("playerInline")).fetchSemanticsNodes().map { it.boundsInRoot }
            val covered = players.any { centerX in it.left..it.right && centerY in it.top..it.bottom }
            // A fixed toolbar occupies the top of the detail scroll viewport. The inline
            // player can cover its right side as well, so use the exposed middle for taps.
            val clearTop = viewport.top + viewport.height * .20f
            if (target.isDisplayed() && centerY in clearTop..viewport.bottom && !covered) return target.assertIsDisplayed()
            val overlappingPlayer = players.filter { centerX in it.left..it.right }.maxOfOrNull { it.bottom }
            val desiredY = maxOf(viewport.center.y, overlappingPlayer?.let { it + (viewport.bottom - it) * .4f } ?: viewport.center.y)
                .coerceIn(clearTop, viewport.bottom - 1f)
            val delta = (centerY - desiredY).coerceIn(-viewport.height * .8f, viewport.height * .8f)
            check(abs(delta) > 1f) { "Detail target cannot be exposed: target=$node, viewport=$viewport, players=$players" }
            page.performSemanticsAction(SemanticsActions.ScrollBy) { scroll -> scroll(0f, delta) }
        }
        throw AssertionError("Detail target remained clipped or covered after eight bounded scrolls: ${target.fetchSemanticsNode()}")
    }

    private fun detailRoute(sourceKey: String, id: String) = TmdbRoute.Detail(
        tmdbId = 0,
        isMovie = false,
        vodRef = TmdbVodRef(sourceKey, id, "同一部电视剧", ""),
    )

    private fun prepareUnboundViewModel(detail: TmdbRoute.Detail): TmdbDetailViewModel {
        lateinit var vm: TmdbDetailViewModel
        main {
            val key = TmdbPlaybackBinding.from(detail.tmdbId, detail.isMovie, detail.vodRef).viewModelKey
            vm = ViewModelProvider(store, ViewModelProvider.NewInstanceFactory())[key, TmdbDetailViewModel::class.java]
            // ID 0 suppresses TMDB requests. Seed only metadata so the actual page can render.
            // Calling start here would hide the regression: first composition must see an unbound VM.
            val field = TmdbDetailViewModel::class.java.getDeclaredField("_state").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val metadata = field.get(vm) as MutableStateFlow<TmdbDetailUiState>
            metadata.value = TmdbDetailUiState(loading = false)
            assertNull(vm.vodRef)
        }
        return vm
    }

    private fun show(initial: TmdbRoute.Detail?, background: @Composable () -> Unit = {}) {
        route.value = initial
        compose.setContent {
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                ShijieTheme(ThemeConfig(uiStyle = appearance.value)) {
                    background()
                    val current = route.value
                    val hostContext = LocalContext.current
                    if (current != null) {
                        TmdbDetailWithPlay(
                            globalPlayer = remember { GlobalPlayerSession(hostContext) },
                            route = current,
                            hazeState = rememberHazeState(),
                            onBack = {},
                            onOpenPerson = {},
                            onOpenSeason = { _, _ -> },
                            onOpenItem = { _, _ -> },
                            onOpenEditMatch = {},
                            onPlayVod = { _, _ -> error("The test must not request playback") },
                            onOpenPersonSheet = { _, _ -> },
                            onPlayWithoutSource = { error("The test must not request playback") },
                            onSkipTmdb = {},
                        )
                    }
                }
            }
        }
        contentShown = true
    }

    private fun awaitLoaded(vm: TmdbDetailViewModel, title: String) {
        compose.waitUntil(8_000) {
            !vm.inline.value.loading && vm.inline.value.info?.name == title && vm.inline.value.sources.isNotEmpty()
        }
        compose.waitForIdle()
    }

    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun payload(id: String, title: String): String {
        val video = JSONObject().put("vod_id", id).put("vod_name", title)
            .put("type_name", "电视剧").put("vod_content", "$title 详情")
            .put("vod_play_from", "$title-main\$\$\$$title-backup")
            .put("vod_play_url", listOf("main", "backup").joinToString("\$\$\$") { line ->
                listOf("opening", "finale").joinToString("#") { episode ->
                    "$title-$line-$episode\$file:///tmdb-inline-ui/$id-$line-$episode.mp4"
                }
            })
        return JSONObject().put("list", JSONArray().put(video)).put("page", 1).put("pagecount", 1).toString()
    }

    private class ReplyGate(val body: String) {
        val started = CountDownLatch(1)
        private val released = CountDownLatch(1)
        fun release() = released.countDown()
        fun awaitRelease() = check(released.await(20, TimeUnit.SECONDS)) { "Fixture was not released" }
        fun awaitStarted() = assertTrue("Expected source detail request was not received", started.await(8, TimeUnit.SECONDS))
    }

    private class FixtureServer : AutoCloseable {
        @Volatile var respond: ((Uri) -> String?)? = null
        private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        private val workers = Executors.newCachedThreadPool()
        private val replies = ConcurrentHashMap<String, ReplyGate>()
        val port get() = socket.localPort

        fun enqueue(path: String, id: String, body: String): ReplyGate =
            ReplyGate(body).also { replies["$path:$id"] = it }

        private val acceptor = thread(isDaemon = true, name = "tmdb-inline-ui-fixture") {
            while (!socket.isClosed) {
                val client = try { socket.accept() } catch (_: Exception) { break }
                workers.execute {
                    try {
                        client.use {
                            it.soTimeout = 5_000
                            val reader = it.getInputStream().bufferedReader()
                            val target = reader.readLine()?.split(' ')?.getOrNull(1) ?: return@execute
                            while (!reader.readLine().isNullOrEmpty()) { /* headers */ }
                            val uri = Uri.parse("http://127.0.0.1$target")
                            val body = respond?.invoke(uri) ?: run {
                                val gate = replies["${uri.path}:${uri.getQueryParameter("ids")}"] ?: return@execute
                                gate.started.countDown()
                                gate.awaitRelease()
                                gate.body
                            }
                            val bytes = body.toByteArray(Charsets.UTF_8)
                            val output = it.getOutputStream()
                            output.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json; charset=utf-8\r\n" +
                                "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.UTF_8))
                            output.write(bytes)
                            output.flush()
                        }
                    } catch (_: Exception) {
                        // ViewModel cancellation or teardown can close a held request.
                    }
                }
            }
        }

        override fun close() {
            replies.values.forEach { it.release() }
            socket.close()
            acceptor.join(1_000)
            workers.shutdownNow()
            workers.awaitTermination(1, TimeUnit.SECONDS)
        }
    }
}
