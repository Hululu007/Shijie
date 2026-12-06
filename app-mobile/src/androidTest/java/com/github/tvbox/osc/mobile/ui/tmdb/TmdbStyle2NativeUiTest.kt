package com.github.tvbox.osc.mobile.ui.tmdb

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.github.tvbox.osc.data.AppDataManager
import com.github.tvbox.osc.mobile.data.Episode
import com.github.tvbox.osc.mobile.data.PlaySource
import com.github.tvbox.osc.mobile.extension.TmdbAction
import com.github.tvbox.osc.mobile.tmdb.ImdbTrailer
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbImages
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.TmdbRoute
import com.github.tvbox.osc.mobile.ui.anim.AppMotion
import com.github.tvbox.osc.mobile.ui.theme.KoreplayTheme
import com.github.tvbox.osc.mobile.ui.theme.HideSystemBars
import com.github.tvbox.osc.mobile.ui.theme.ThemeConfig
import com.github.tvbox.osc.mobile.ui.theme.UiStyle
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.jessyan.autosize.AutoSize
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import xyz.doikki.videoplayer.exo.LocalImdbTrailerFixture
import xyz.doikki.videoplayer.player.VideoView

/**
 * Normal acceptance tests use a loopback TMDB fixture, including artwork. The explicit
 * realTmdb=true entry instead checks the configured service without replacing its credentials.
 * Screenshots are saved under files/style2-native-acceptance in the target application.
 */
class TmdbStyle2NativeUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val testName = TestName()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val store = ViewModelStore()
    private lateinit var fixture: NativeTmdbFixture
    private lateinit var vm: TmdbDetailViewModel
    private var shown by mutableStateOf(false)
    private var navigationRoute by mutableStateOf<TmdbRoute?>(null)
    private var navigationForward by mutableStateOf(true)
    private var navigationFullscreen by mutableStateOf(false)
    private var navigationFrameTick by mutableIntStateOf(0)
    private var navigationRecorder: NativeNavigationRecorder? = null
    private var previewEnabled by mutableStateOf(false)
    private var sourceIndex by mutableIntStateOf(0)
    private val playedEpisode = AtomicInteger(-1)
    private val playRequests = AtomicInteger(0)
    private val backRequests = AtomicInteger(0)
    private val editMatchRequests = AtomicInteger(0)
    private val episodesRequests = AtomicInteger(0)
    private val actionRequests = CopyOnWriteArrayList<String>()
    private var openedItem: Pair<Int, Boolean>? = null
    private var openedTrailer: String? = null
    private val savedStrings = linkedMapOf<String, String?>()
    private val savedBooleans = linkedMapOf<String, Boolean?>()
    private var savedMdbKey = ""
    private var savedAutoplay = true
    private var savedPlayerType: Int? = null
    private val previewCacheEntries = mutableListOf<LocalImdbTrailerFixture.Entry>()
    private var favoriteCleanup: TmdbVodRef? = null
    private var currentStage = "setup"
    private var realArtworkMode = false
    @Volatile private var lastArtwork = PortraitSheetArtwork()
    private data class ArtworkFrame(val time: Long, val artwork: PortraitSheetArtwork)
    private val artworkFrames = CopyOnWriteArrayList<ArtworkFrame>()
    private val movieOverview = "电影简介：一名旅人带着旧地图，穿过海岸与群山，寻找失散多年的家人。这是用于原生详情页验收的完整故事简介。"

    @Before fun setUp() {
        realArtworkMode = testName.methodName == "manualConfiguredArtworkLoadsForPortraitAndLandscape" &&
            InstrumentationRegistry.getArguments().getString("realTmdb") == "true"
        fixture = NativeTmdbFixture()
        progress(if (realArtworkMode) "configured TMDB mode; credentials and proxies retained" else "fixture started at ${fixture.baseUrl}")
        main {
            listOf("tmdbAccessToken", "tmdbApiProxy", "tmdbImageProxy", "tmdbDetailSelectedSeasons")
                .forEach { savedStrings[it] = Hawk.get<String?>(it, null) }
            listOf("tmdbIntegrationEnabled", "tmdbDisableDetailJump", "tmdbInlinePlaybackStyle2Enabled")
                .forEach { savedBooleans[it] = Hawk.get<Boolean?>(it, null) }
            savedMdbKey = TmdbStore.mdbListKey
            savedAutoplay = TmdbStore.trailerAutoplayEnabled
            savedPlayerType = Hawk.get<Int?>(HawkConfig.PLAY_TYPE, null)
            if (!realArtworkMode) {
                TmdbStore.accessToken = "local-native-ui-fixture"
                TmdbStore.apiProxy = fixture.baseUrl
                TmdbStore.imageProxy = fixture.baseUrl
                TmdbStore.saveSelectedSeason(fixture.tvId, 1)
            }
            TmdbStore.mdbListKey = ""
            TmdbStore.trailerAutoplayEnabled = false
            TmdbStore.integrationEnabled = true
            TmdbStore.inlinePlaybackEnabled = false
            TmdbStore.style2Enabled = true
            vm = ViewModelProvider(store, ViewModelProvider.NewInstanceFactory())[TmdbDetailViewModel::class.java]
        }
    }

    @After fun tearDown() {
        progress("teardown begin")
        try {
            main { shown = false }
            compose.waitForIdle()
        } finally {
            compose.mainClock.autoAdvance = true
            main {
                store.clear()
                TmdbStore.setLockedLogo(fixture.movieId, true, null)
                TmdbStore.setLockedLogo(fixture.tvId, false, null)
                savedStrings.forEach { (key, value) -> if (value == null) Hawk.delete(key) else Hawk.put(key, value) }
                savedBooleans.forEach { (key, value) -> if (value == null) Hawk.delete(key) else Hawk.put(key, value) }
                TmdbStore.mdbListKey = savedMdbKey
                TmdbStore.trailerAutoplayEnabled = savedAutoplay
                savedPlayerType.let { if (it == null) Hawk.delete(HawkConfig.PLAY_TYPE) else Hawk.put(HawkConfig.PLAY_TYPE, it) }
            }
            try {
                favoriteCleanup?.let { ref ->
                    val dao = AppDataManager.get().vodCollectDao
                    dao.getVodCollect(ref.sourceKey, ref.vodId)?.let { dao.delete(it) }
                }
                previewCacheEntries.forEach { it.close() }
            } finally {
                fixture.close()
                progress("teardown complete")
            }
        }
    }

    @Test fun portraitMovieUsesNativeSynopsisPersonGalleryAndRecommendations() {
        stage("portrait/hero") {
            show(movie = true, landscape = false)
            awaitText(movieOverview)
            screenshot("portrait-movie-hero.png")
            assertNoWebView()
        }
        stage("portrait/synopsis open") {
            revealOnPage(compose.onNodeWithText(movieOverview)).performClick()
            awaitText("Native Fixture Film")
            compose.onNodeWithText("首播 / 上映").assertIsDisplayed()
            compose.onNodeWithText("已上映").assertIsDisplayed()
            screenshot("portrait-movie-synopsis.png")
            assertNoWebView()
        }
        stage("portrait/synopsis close") {
            closeOverlay(scrollToButton = true, absentText = "Native Fixture Film")
        }
        stage("portrait/person open") {
            revealOnPage(compose.onNodeWithText("测试演员")).performClick()
            awaitText("这是一份通过本地接口加载的演员资料。")
            compose.onNodeWithText("生日：1990-01-02").assertIsDisplayed()
            compose.onNodeWithText("代表作品").performScrollTo().assertIsDisplayed()
            screenshot("portrait-person.png")
            assertNoWebView()
        }
        stage("portrait/person close") {
            // The person header may have scrolled above the sheet viewport while inspecting works.
            closeOverlay(scrollToButton = true, absentText = "这是一份通过本地接口加载的演员资料。")
        }
        stage("portrait/trailer") {
            revealOnPage(compose.onNodeWithText("本地预告片")).assertIsDisplayed()
            compose.onNodeWithText("2:05").assertIsDisplayed()
            compose.onNodeWithText("本地预告片").performClick()
            compose.runOnIdle { assertEquals("vi-native-fixture", openedTrailer) }
        }
        stage("portrait/gallery open") {
            revealOnPage(compose.onNodeWithText("相册"))
            revealOnPage(compose.onAllNodes(hasContentDescription("背景图"))[0]).performClick()
            awaitText("1 / 3")
        }
        stage("portrait/gallery next") {
            compose.onNodeWithText("下一张").performClick()
            compose.onNodeWithText("2 / 3").assertIsDisplayed()
            compose.onNodeWithText("下一张").performClick()
            compose.onNodeWithText("3 / 3").assertIsDisplayed()
            compose.waitUntil(5_000) { fixture.paths.any { it.endsWith("/fixture-backdrop-fr.png") } }
            assertTrue("补充详情的语言过滤不能覆盖全语言图库里的法语图片。",
                vm.state.value.images?.backdrops?.any { it.filePath == "/fixture-backdrop-fr.png" } == true)
            screenshot("portrait-gallery-lightbox.png")
            assertNoWebView()
        }
        stage("portrait/gallery set hero") {
            compose.onNodeWithText("设为头图").performClick()
            compose.onNodeWithText("设为头图").assertDoesNotExist()
        }
        stage("portrait/logo open") {
            revealOnPage(compose.onNodeWithText("相册"))
            revealOnPage(compose.onNodeWithText("Logo")).performClick()
            revealOnPage(compose.onNodeWithContentDescription("Logo")).performClick()
            awaitText("锁定此 Logo")
        }
        stage("portrait/logo lock and unlock") {
            compose.onNodeWithText("锁定此 Logo").performClick()
            compose.onNodeWithText("解除 Logo 锁定").assertIsDisplayed()
            compose.runOnIdle { assertEquals("/fixture-logo.png", TmdbStore.lockedLogo(fixture.movieId, true)) }
            compose.onNodeWithText("解除 Logo 锁定").performClick()
            closeOverlay(absentText = "锁定此 Logo")
        }
        stage("portrait/recommendation navigation") {
            revealOnPage(compose.onNodeWithText("推荐作品")).assertIsDisplayed().performClick()
            compose.runOnIdle {
                // The fixture intentionally omits media_type, as TMDB movie recommendations often do.
                assertEquals(fixture.recommendedId to true, openedItem)
            }
            assertTrue(fixture.paths.any { it.startsWith("/3/person/${fixture.personId}") })
        }
    }

    @Test fun televisionKeepsAllEpisodesPlayableAcrossRangeJumpsAndSeasonChanges() {
        currentStage = "television"
        progress("BEGIN")
        show(movie = false, landscape = false)
        compose.waitUntil(10_000) { vm.state.value.featuredSeason?.seasonNumber == 1 }
        awaitText("第18集标题")
        revealOnPage(compose.onNodeWithText("第18集标题")).assertIsDisplayed()
        compose.onNodeWithText("S01E18").assertIsDisplayed()
        screenshot("portrait-series-playing18.png")

        revealOnPage(compose.onNodeWithText("21-24")).performClick()
        awaitText("第21集标题")
        val rail = SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange) and
            hasAnyDescendant(hasText("第21集标题"))
        // An index in the full season remains addressable after a range jump. A ten-item slice fails.
        compose.onNode(rail).performScrollToIndex(23)
        revealOnPage(compose.onNodeWithText("第24集标题")).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(24, playedEpisode.get()) }
        screenshot("portrait-series-last-episode.png")
        assertNoWebView()

        revealOnPage(compose.onNodeWithText("主线路")).performClick()
        compose.onNodeWithText("备用线路").assertIsDisplayed()
        screenshot("portrait-series-source-picker.png")
        assertNoWebView()
        compose.onNodeWithText("备用线路").performClick()
        compose.runOnIdle { assertEquals(1, sourceIndex) }
        revealOnPage(compose.onNodeWithText("第1季")).performClick()
        compose.onNodeWithText("特别篇").assertDoesNotExist()
        compose.onNodeWithText("第 2 季").assertIsDisplayed()
        screenshot("portrait-series-season-picker.png")
        assertNoWebView()
        compose.onNodeWithText("第 2 季").performClick()
        compose.waitUntil(10_000) { vm.state.value.featuredSeason?.seasonNumber == 2 }
        awaitText("第二季开场")
        revealOnPage(compose.onNodeWithText("第二季开场")).assertIsDisplayed()
        screenshot("portrait-series-season2.png")
        assertNoWebView()
        progress("END")
    }

    @Test fun landscapeMovieKeepsBodyAndNativeDialogsAvailable() {
        stage("landscape/hero") {
            show(movie = true, landscape = true)
            awaitText(movieOverview)
            screenshot("landscape-movie-hero.png")
        }
        stage("landscape/synopsis open") {
            revealOnPage(compose.onNodeWithText(movieOverview)).performClick()
            awaitText("Native Fixture Film")
            compose.onNodeWithText("出品 / 平台").performScrollTo().assertIsDisplayed()
            screenshot("landscape-movie-synopsis.png")
            assertNoWebView()
        }
        stage("landscape/synopsis close") {
            closeOverlay(scrollToButton = true, absentText = "Native Fixture Film")
        }
        stage("landscape/recommendation visible") {
            revealOnPage(compose.onNodeWithText("相似作品")).assertIsDisplayed()
            revealOnPage(compose.onNodeWithText("推荐作品")).assertIsDisplayed()
            screenshot("landscape-movie-body.png")
            assertNoWebView()
            compose.onNodeWithText("推荐作品").performClick()
            compose.runOnIdle { assertEquals(fixture.recommendedId to true, openedItem) }
        }
    }

    @Test fun cachedTrailerAutoplaysMutedPausesOffscreenAndKeepsHeroSwipeAvailable() {
        val videoId = "vi${System.currentTimeMillis()}${Random.nextInt(1000, 9999)}"
        val bytes = instrumentation.context.assets.open("drama-preload-test.mp4").use { it.readBytes() }
        previewCacheEntries += LocalImdbTrailerFixture.seed(instrumentation.targetContext, videoId, bytes)
        stage("preview/prepare cached clip") {
            main { Hawk.put(HawkConfig.PLAY_TYPE, 2) }
            show(movie = true, landscape = false, trailers = listOf(ImdbTrailer(videoId, "", "本地缓存预告片", null, 30)))
            awaitText(movieOverview)
            assertTrue("预览关闭时不应创建播放器。", players().isEmpty())
            main {
                TmdbStore.trailerAutoplayEnabled = true
                previewEnabled = true
            }
            // The production dwell is 1.5 seconds; the decoder must not start immediately.
            SystemClock.sleep(300)
            assertTrue("预告片应等待主视觉停留后再自动播放。", players().isEmpty())
        }
        lateinit var player: VideoView<*>
        stage("preview/first frame and mute button") {
            waitForPlayer(12_000) { current -> current.size == 1 && current.single().let {
                it.isPlaying && it.alpha >= .99f && it.videoSize.all { size -> size > 0 } && it.currentPosition > 200
            } }
            player = players().single()
            assertPlayer("自动播放应默认静音。") { player.isMute }
            compose.onNodeWithContentDescription("开启预告片声音").assertIsDisplayed().performClick()
            waitForPlayer(3_000) { it.singleOrNull() === player && !player.isMute }
            compose.onNodeWithContentDescription("静音预告片").assertIsDisplayed()
            // Exercise a button drawn over the running video as well as its sound toggle.
            compose.onNodeWithContentDescription("播放预告片").performClick()
            compose.runOnIdle { assertEquals(videoId, openedTrailer) }
            assertPlayer("预告按钮不应打断背景视频。") { player.isPlaying && !player.isMute }
            screenshot("portrait-trailer-first-frame.png")
            assertNoWebView()
        }
        stage("preview/scroll pauses same decoder") {
            val page = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            val viewport = page.fetchSemanticsNode().boundsInRoot
            page.performSemanticsAction(SemanticsActions.ScrollBy) { scrollBy -> scrollBy(0f, viewport.height * .95f) }
            waitForPlayer(4_000) { it.singleOrNull() === player && !player.isPlaying && player.isMute }
            var stoppedAt = 0L
            main { stoppedAt = player.currentPosition }
            SystemClock.sleep(400)
            assertPlayer("主视觉离屏后播放进度应暂停。") { abs(player.currentPosition - stoppedAt) < 200 }
            val offset = page.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
            page.performSemanticsAction(SemanticsActions.ScrollBy) { scrollBy -> scrollBy(0f, -offset) }
            waitForPlayer(4_000) { it.singleOrNull() === player && player.isPlaying && !player.isMute && player.currentPosition > stoppedAt + 200 }
        }
        stage("preview/native overlay pauses and resumes") {
            revealOnPage(compose.onNodeWithText(movieOverview)).performClick()
            awaitText("Native Fixture Film")
            waitForPlayer(3_000) { it.singleOrNull() === player && !player.isPlaying && player.isMute }
            main { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText("Native Fixture Film").assertDoesNotExist()
            val page = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            val offset = page.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
            page.performSemanticsAction(SemanticsActions.ScrollBy) { scrollBy -> scrollBy(0f, -offset) }
            waitForPlayer(4_000) { it.singleOrNull() === player && player.isPlaying && !player.isMute }
        }
        stage("preview/touch swipe changes artwork and releases old decoder") {
            val originalUrl = lastArtwork.url
            assertTrue(originalUrl.isNotBlank())
            // A real touch gesture catches an Android video layer consuming carousel input.
            compose.onNodeWithTag("tmdb-style2-hero-pager").performTouchInput {
                swipe(Offset(width * .85f, height * .25f), Offset(width * .15f, height * .25f), 450)
            }
            compose.waitUntil(5_000) { lastArtwork.url.isNotBlank() && lastArtwork.url != originalUrl }
            waitForPlayer(5_000) { current -> current.none { it === player } && !player.isPlaying }
            main { previewEnabled = false }
            waitForPlayer(5_000) { it.isEmpty() }
            assertNoWebView()
        }
    }

    @Test fun artworkColorFollowsDecodedHeroWithoutWineRedFlashOrLateResults() {
        fixture.colorTimingMode = true
        fixture.holdBackdrop = true
        fun isBlue(artwork: PortraitSheetArtwork): Boolean = artwork.tint.blue > artwork.tint.red * 1.4f && artwork.tint.blue > .12f
        fun isGreen(artwork: PortraitSheetArtwork): Boolean = artwork.tint.green > artwork.tint.red * 1.4f && artwork.tint.green > artwork.tint.blue * 1.2f
        fun isRed(artwork: PortraitSheetArtwork): Boolean = artwork.tint.red > artwork.tint.green * 1.5f && artwork.tint.red > artwork.tint.blue * 1.5f && artwork.tint.red > .12f
        fun swipeNext() {
            compose.onNodeWithTag("tmdb-style2-hero-pager").performTouchInput {
                swipe(Offset(width * .85f, height * .20f), Offset(width * .15f, height * .20f), 350)
            }
        }
        stage("color/blue bottom ignores red ornament and has no red fallback") {
            show(movie = true, landscape = false, trailers = emptyList())
            compose.waitUntil(5_000) { isBlue(lastArtwork) }
            compose.waitForIdle()
            assertTrue("蓝色海报加载期间不应出现酒红色或红色装饰取色。", artworkFrames.none { isRed(it.artwork) })
            val firstBlue = artworkFrames.first { isBlue(it.artwork) }
            val completed = fixture.imageCompletedAt["/t/p/w780/fixture-poster.png"]
            assertNotNull("海报应通过实际图片请求加载。", completed)
            assertTrue("图片完成后取色不应再等待独立下载：${firstBlue.time - completed!!}ms", firstBlue.time - completed < 900)
            screenshot("color-blue-hero.png")
        }
        stage("color/pending image holds blue and late green result cannot recolor it") {
            swipeNext()
            compose.waitUntil(3_000) { fixture.paths.any { it.endsWith("/fixture-backdrop.png") } }
            compose.waitForIdle()
            assertTrue("新图未解码时应保留已显示海报的底色。", isBlue(lastArtwork))
            assertTrue("慢图加载时不应出现酒红兜底。", artworkFrames.none { isRed(it.artwork) })
            compose.onNodeWithTag("tmdb-style2-hero-pager").performScrollToIndex(0)
            compose.waitUntil(3_000) { lastArtwork.url.endsWith("/fixture-poster.png") && isBlue(lastArtwork) }
            fixture.releaseBackdrop.countDown()
            compose.waitUntil(5_000) { vm.bottomColors.value.keys.any { it.contains("/fixture-backdrop.png|") } }
            compose.waitForIdle()
            assertTrue("已离开的绿色图晚返回时不能改变当前蓝色海报底色。", lastArtwork.url.endsWith("/fixture-poster.png") && isBlue(lastArtwork))
            compose.onNodeWithTag("tmdb-style2-hero-pager").performScrollToIndex(1)
            compose.waitUntil(5_000) { isGreen(lastArtwork) && lastArtwork.url.endsWith("/fixture-backdrop.png") }
            compose.waitForIdle()
            screenshot("color-green-hero.png")
        }
        stage("color/real red artwork stays red and rapid switching cannot apply stale color") {
            swipeNext()
            compose.waitUntil(5_000) { lastArtwork.url.endsWith("/fixture-backdrop2.png") && isRed(lastArtwork) }
            compose.waitForIdle()
            screenshot("color-red-hero.png")
            val pager = compose.onNodeWithTag("tmdb-style2-hero-pager")
            pager.performScrollToIndex(0)
            pager.performScrollToIndex(2)
            pager.performScrollToIndex(0)
            compose.waitUntil(5_000) { lastArtwork.url.endsWith("/fixture-poster.png") && isBlue(lastArtwork) }
            compose.waitForIdle()
            assertTrue("快速切回蓝色海报后不应被旧请求覆盖。", isBlue(lastArtwork))
            assertTrue("最终底色应对应当前海报。", lastArtwork.url.endsWith("/fixture-poster.png"))
            assertNoWebView()
        }
    }

    @Test fun favoritesPersistAndNativeActionsDispatchWithoutBreakingBack() {
        val ref = TmdbVodRef("native-style2-${fixture.tvId}", "fixture-${fixture.tvId}", "原生收藏验收", "${fixture.baseUrl}/t/p/w500/fixture-poster.png")
        favoriteCleanup = ref
        val dao = AppDataManager.get().vodCollectDao
        assertNull("验收记录必须是独立的新收藏。", dao.getVodCollect(ref.sourceKey, ref.vodId))
        val action = TmdbAction("native.fixture.action", "测试扩展", Icons.Rounded.Star, 0) {}
        stage("actions/save favorite") {
            main { TmdbStore.inlinePlaybackEnabled = true }
            show(movie = false, landscape = false, vodRef = ref, actions = listOf(action))
            awaitText("剧集简介：跟随主人公完成二十四段旅程。")
            compose.onNodeWithContentDescription("收藏").assertIsDisplayed().performClick()
            compose.waitUntil(5_000) { dao.getVodCollect(ref.sourceKey, ref.vodId) != null }
            compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription("取消收藏")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("取消收藏").assertIsDisplayed()
            val saved = dao.getVodCollect(ref.sourceKey, ref.vodId)
            assertNotNull(saved)
            assertEquals(ref.vodName, saved!!.name)
            assertEquals(ref.pic, saved.pic)
            assertEquals(ref.sourceKey, saved.sourceKey)
            assertEquals(ref.vodId, saved.vodId)
        }
        stage("actions/restore favorite after page recreation") {
            main { shown = false }
            compose.waitForIdle()
            main { shown = true }
            compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription("取消收藏")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("取消收藏").assertIsDisplayed().performClick()
            compose.waitUntil(5_000) { dao.getVodCollect(ref.sourceKey, ref.vodId) == null }
            compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription("收藏")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("收藏").assertIsDisplayed()
        }
        stage("actions/play match episodes and extension callbacks") {
            revealOnPage(compose.onNodeWithText("播放")).performClick()
            revealOnPage(compose.onNodeWithContentDescription("编辑匹配")).performClick()
            revealOnPage(compose.onNodeWithContentDescription("选集")).performClick()
            revealOnPage(compose.onNodeWithContentDescription("测试扩展")).performClick()
            compose.runOnIdle {
                assertEquals(1, playRequests.get())
                assertEquals(1, editMatchRequests.get())
                assertEquals(1, episodesRequests.get())
                assertEquals(listOf(action.id), actionRequests.toList())
            }
        }
        stage("actions/system back dismisses overlay before page back") {
            revealOnPage(compose.onNodeWithText("剧集简介：跟随主人公完成二十四段旅程。")).performClick()
            awaitText("Native Fixture Series")
            main { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText("Native Fixture Series").assertDoesNotExist()
            assertEquals(0, backRequests.get())
            compose.onNodeWithContentDescription("返回").assertIsDisplayed().performClick()
            assertEquals(1, backRequests.get())
            assertNoWebView()
        }
    }

    @Test fun allLanguageMovieAndTvImagesKeepUnlabelledArtwork() {
        stage("api/all image languages") {
            val (movieImages, tvImages) = runBlocking {
                TmdbApi.getMovieImages(fixture.movieId, allLanguages = true) to
                    TmdbApi.getTvImages(fixture.tvId, allLanguages = true)
            }
            fun assertCategories(label: String, images: TmdbImages) {
                assertTrue("$label 背景图不能被默认中文参数过滤。", images.backdrops.isNotEmpty())
                assertTrue("$label 海报不能被默认中文参数过滤。", images.posters.isNotEmpty())
                assertTrue("$label Logo 不能被默认中文参数过滤。", images.logos.isNotEmpty())
                assertTrue("$label 全语言背景图必须保留法语资源。", images.backdrops.any { it.filePath == "/fixture-backdrop-fr.png" })
            }
            assertCategories("电影", movieImages)
            assertCategories("剧集", tvImages)
            assertTrue(fixture.requests.any { it.path == "/3/movie/${fixture.movieId}/images" && it.getQueryParameter("language") == null })
            assertTrue(fixture.requests.any { it.path == "/3/tv/${fixture.tvId}/images" && it.getQueryParameter("language") == null })
        }
    }

    @Test fun landscapeNavigationKeepsTransparentStatusBarAndStableGeometry() {
        lateinit var recorder: NativeNavigationRecorder
        lateinit var entryBars: NativeSystemBars
        var recorderReady = false
        try {
            stage("navigation/visible system bars before entry") {
                setOrientation(landscape = true)
                main { vm.start(fixture.movieId, true, null) }
                compose.waitUntil(10_000) { !vm.state.value.loading && vm.state.value.images != null }
                show(movie = true, landscape = true, navigationOverlay = true)
                compose.waitUntil(5_000) { compose.activity.window.decorView.hasWindowFocus() }
                configureTransparentSystemBars()
                awaitNavigationBars("进入前可用系统栏必须真实可见") {
                    systemBars().let { it.statusVisible && it.statusTop > 0 && (!it.navigationAvailable || it.navigationVisible) }
                }
                entryBars = systemBars()
                progress("initial system bars: " + nativeWindowDiagnostics())
                main {
                    recorder = NativeNavigationRecorder(findComposeRoot())
                    navigationRecorder = recorder
                    recorderReady = true
                }
                compose.mainClock.autoAdvance = false
            }
            stage("navigation/entry preserves visible transparent status bar") {
                recorder.phase = "entry"
                val clockStart = compose.mainClock.currentTime
                main { navigationRoute = TmdbRoute.Detail(fixture.movieId, true, null) }
                pumpNavigationUntil(6_000) {
                    recorder.frames.count { it.phase == "entry" } >= 3 &&
                        compose.mainClock.currentTime - clockStart >= AppMotion.Duration + 64L && lastArtwork.url.isNotBlank()
                }
                pumpNavigationFor(500)
                val entry = recorder.frames.filter { it.phase == "entry" }
                val settled = entry.last()
                assertVisibleNavigationBars(entry, entryBars, "进入详情")
                assertStableNavigationGeometry(entry, settled, "进入详情")
                assertTrue("海报必须从屏幕顶边绘制到透明状态栏下方。", settled.hero.top <= 1f)
                assertTrue("返回按钮必须避开状态栏时间、电量所在区域。", settled.back.top >= entryBars.statusTop)
                assertArtworkUnderTransparentStatusBar(entryBars.statusTop)
                screenshot("landscape-navigation-visible-transparent-status.png")
                assertNoWebView()
            }
            val settled = recorder.frames.last()
            stage("navigation/status bar remains visible while details settle") {
                recorder.phase = "visible-status"
                pumpNavigationFor(700)
                val frames = recorder.frames.filter { it.phase == "visible-status" }
                assertVisibleNavigationBars(frames, entryBars, "详情停留")
                assertStableNavigationGeometry(frames, settled, "详情停留")
                assertArtworkUnderTransparentStatusBar(entryBars.statusTop)
            }
            stage("navigation/fullscreen owner hides then restores detail status bar") {
                // The inline fullscreen player uses this same window-scoped request.
                // Exercise its ownership without requiring playback, codecs or rotation.
                recorder.phase = "fullscreen-owner"
                main { navigationFullscreen = true }
                pumpNavigationUntil(5_000) { systemBars().hidden && recorder.frames.lastOrNull()?.observedSafeTop == 0 }
                pumpNavigationFor(250)
                main { navigationFullscreen = false }
                pumpNavigationUntil(5_000) { systemBars().let {
                    it.statusVisible && it.statusTop > 0 && it.navigationVisible == entryBars.navigationVisible
                } }
                pumpNavigationFor(250)
                val fullscreenFrames = recorder.frames.filter { it.phase == "fullscreen-owner" }
                assertTrue("全屏请求必须实际隐藏状态栏，再恢复为详情可见状态。",
                    fullscreenFrames.any { it.observedSafeTop == 0 } && fullscreenFrames.any { it.observedSafeTop > 0 })
                assertStableNavigationGeometry(fullscreenFrames, settled, "全屏请求与详情交接")
                assertArtworkUnderTransparentStatusBar(entryBars.statusTop)
            }
            stage("navigation/back preserves system bars and outgoing geometry") {
                recorder.phase = "exit"
                compose.onNodeWithContentDescription("返回").assertIsDisplayed().performClick()
                val clockStart = compose.mainClock.currentTime
                pumpNavigationUntil(6_000) { compose.mainClock.currentTime - clockStart >= AppMotion.Duration + 64L }
                compose.onNodeWithTag("tmdb-style2-navigation-page").assertDoesNotExist()
                assertEquals(1, backRequests.get())
                val exit = recorder.frames.filter { it.phase == "exit" }
                assertTrue("返回动画必须采集到仍在退出的详情页。", exit.isNotEmpty())
                assertVisibleNavigationBars(exit, entryBars, "返回详情")
                assertStableNavigationGeometry(exit, settled, "返回详情")
                assertTrue("离开横屏详情后系统栏应保持进入前的可见状态。", systemBars().let {
                    it.statusVisible == entryBars.statusVisible && it.navigationVisible == entryBars.navigationVisible && it.statusTop > 0
                })
                screenshot("landscape-navigation-after-back.png")
            }
        } finally {
            if (recorderReady) recorder.save()
            main { shown = false; navigationRecorder = null }
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
        }
    }

    @Test fun loadingPageKeepsKnownTitleAndGeometryUntilContentArrives() {
        val knownTitle = "已知片名加载验收"
        val ref = TmdbVodRef("native-loading", "fixture-${fixture.tvId}", knownTitle, null)
        fixture.holdDetail = true
        try {
            stage("loading/known title and responsive back") {
                show(movie = false, landscape = false, vodRef = ref, awaitLoaded = false)
                compose.waitUntil(5_000) { fixture.paths.contains("/3/tv/${fixture.tvId}") }
                assertTrue("详情接口未返回时应保留加载状态。", vm.state.value.loading)
                assertEquals("等待详情不能显示错误。", "", vm.state.value.error)
                compose.onNodeWithTag("tmdb-style2-loading").assertIsDisplayed()
                compose.onNodeWithText(knownTitle).assertIsDisplayed()
                compose.onNodeWithText("加载中").assertIsDisplayed()
                compose.onNodeWithText("无法加载影片详情").assertDoesNotExist()
                compose.onNodeWithContentDescription("返回").assertIsDisplayed().performClick()
                compose.runOnIdle { assertEquals("加载期间返回按钮应立即响应。", 1, backRequests.get()) }

                compose.mainClock.autoAdvance = false
                fun geometry() = listOf(
                    compose.onNodeWithTag("tmdb-style2-loading-hero").fetchSemanticsNode().boundsInRoot,
                    compose.onNodeWithTag("tmdb-style2-loading-episodes").fetchSemanticsNode().boundsInRoot,
                    compose.onNodeWithContentDescription("返回").fetchSemanticsNode().boundsInRoot,
                    compose.onNodeWithText(knownTitle).fetchSemanticsNode().boundsInRoot,
                )
                val initialGeometry = geometry()
                screenshot("loading-known-title.png")
                compose.mainClock.advanceTimeBy(800)
                screenshot("loading-breathe.png")
                assertEquals("呼吸动画只能改变绘制效果，不能移动片名、返回和占位布局。", initialGeometry, geometry())
                assertTrue("加载动画不能提前结束接口等待。", vm.state.value.loading)
                assertNoWebView()
            }
            stage("loading/native content replaces skeleton") {
                fixture.releaseDetail.countDown()
                compose.mainClock.autoAdvance = true
                compose.waitUntil(10_000) { !vm.state.value.loading }
                assertEquals("详情放行后应正常展示内容。", "", vm.state.value.error)
                awaitText("剧集简介：跟随主人公完成二十四段旅程。")
                compose.waitUntil(5_000) {
                    compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, "tmdb-style2-loading"))
                        .fetchSemanticsNodes().isEmpty()
                }
                compose.onNodeWithText("无法加载影片详情").assertDoesNotExist()
                screenshot("loaded-content.png")
                assertNoWebView()
            }
        } finally {
            fixture.releaseDetail.countDown()
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun loadingSkeletonMatchesPortraitAndLandscapeGeometry() {
        listOf(false, true).forEach { landscape ->
            val orientation = if (landscape) "landscape" else "portrait"
            stage("skeleton/$orientation") {
                setOrientation(landscape)
                compose.activityRule.scenario.onActivity { activity ->
                    activity.setContent {
                        KoreplayTheme(ThemeConfig(uiStyle = UiStyle.CLASSIC)) {
                            Style2Typography {
                                val configuration = LocalConfiguration.current
                                TmdbStyle2Skeleton(landscape, configuration.screenWidthDp.dp, configuration.screenHeightDp.dp,
                                    showEpisodes = true, title = "原生验收剧集")
                            }
                        }
                    }
                }
                compose.onNodeWithTag("tmdb-style2-loading").assertIsDisplayed()
                val hero = compose.onNodeWithTag("tmdb-style2-loading-hero").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val episodes = compose.onNodeWithTag("tmdb-style2-loading-episodes").fetchSemanticsNode().boundsInRoot
                val root = compose.onNodeWithTag("tmdb-style2-loading").fetchSemanticsNode().boundsInRoot
                assertTrue("骨架主视觉需在首屏内。", hero.top >= root.top && hero.top < root.bottom && hero.height > 0)
                assertTrue("季与分集骨架应位于主视觉下方。", episodes.top >= hero.bottom - 1f)
                assertTrue("首屏需要露出季与分集占位。", episodes.top < root.bottom)
                screenshot("skeleton-$orientation.png")
                assertNoWebView()
                assertTrue("骨架视觉验收不应请求网络。", fixture.paths.isEmpty())
            }
        }
    }

    /** Run this method explicitly with -e realTmdb true; -e tmdbId <TV id> defaults to 1399. */
    @Test fun manualConfiguredArtworkLoadsForPortraitAndLandscape() {
        assumeTrue("真实 TMDB 验收需要显式传入 realTmdb=true；常规套件跳过此项。", realArtworkMode)
        assertTrue("真实 TMDB 验收缺少已配置的访问令牌，请先在应用中配置 TMDB 后重试。", TmdbStore.accessToken.isNotBlank())
        val suppliedId = InstrumentationRegistry.getArguments().getString("tmdbId")
        val id = suppliedId?.toIntOrNull() ?: if (suppliedId == null) 1399 else 0
        assertTrue("tmdbId 必须是有效的 TMDB 剧集正整数 ID。", id > 0)
        main { TmdbStore.saveSelectedSeason(id, 1) }
        listOf(false, true).forEach { landscape ->
            val orientation = if (landscape) "landscape" else "portrait"
            stage("real/$orientation artwork") {
                show(movie = false, landscape = landscape, mediaId = id, navigationOverlay = true)
                compose.waitUntil(30_000) { vm.state.value.images != null }
                val state = vm.state.value
                assertFalse("真实 TMDB 数据未返回海报路径。", state.posterPath.isNullOrBlank())
                assertFalse("真实 TMDB 数据未返回背景图路径。", state.backdropPath.isNullOrBlank())
                val images = checkNotNull(state.images)
                assertTrue("真实 TMDB images API 没有返回背景图，相册不能依赖详情补充数据掩盖空结果。", images.backdrops.isNotEmpty())
                assertTrue("真实 TMDB images API 没有返回海报，相册不能依赖详情补充数据掩盖空结果。", images.posters.isNotEmpty())
                compose.waitUntil(10_000) { lastArtwork.url.isNotBlank() }
                assertConfiguredArtworkDecodes("$orientation poster", TmdbApi.getImageUrl(state.posterPath, "w780"))
                assertConfiguredArtworkDecodes("$orientation backdrop", TmdbApi.getImageUrl(state.backdropPath, "w1280"))
                // Use the actual URL selected by the page rather than assuming which poster won.
                assertConfiguredArtworkDecodes("$orientation selected hero", lastArtwork.url)
                screenshot("real-$orientation-series-hero.png")
                assertNoWebView()
            }
            stage("real/$orientation source picker") {
                compose.waitUntil(30_000) { vm.state.value.featuredSeason != null && !vm.state.value.featuredSeasonLoading }
                revealOnPage(compose.onNodeWithText("主线路")).performClick()
                compose.onNodeWithText("备用线路").assertIsDisplayed()
                screenshot("real-$orientation-series-source-picker.png")
                assertNoWebView()
                compose.onNodeWithText("备用线路").performClick()
                compose.runOnIdle { assertEquals(1, sourceIndex) }
            }
            stage("real/$orientation season picker") {
                val state = vm.state.value
                val seasons = state.tv?.seasons.orEmpty().filter { it.seasonNumber > 0 }
                assertTrue("季菜单验收需要至少两季的剧集，默认 tmdbId=1399。", seasons.size > 1)
                val season = checkNotNull(state.featuredSeasonNumber ?: state.featuredSeason?.seasonNumber)
                revealOnPage(compose.onNodeWithText("第${season}季")).performClick()
                compose.onNodeWithText("第 $season 季").assertIsDisplayed()
                screenshot("real-$orientation-series-season-picker.png")
                assertNoWebView()
                compose.onNodeWithText("第 $season 季").performClick()
            }
            stage("real/$orientation gallery") {
                revealOnPage(compose.onNodeWithText("相册")).assertIsDisplayed()
                val backdrop = compose.onAllNodes(hasContentDescription("背景图"))[0]
                revealOnPage(backdrop)
                screenshot("real-$orientation-series-gallery-list.png")
                backdrop.performClick()
                compose.onNodeWithContentDescription("相册预览").assertIsDisplayed()
                compose.onNodeWithText("下一张").assertIsDisplayed()
                compose.waitUntil(30_000) { compose.onAllNodes(hasText("图片加载中…")).fetchSemanticsNodes().isEmpty() }
                compose.onNodeWithText("图片加载失败").assertDoesNotExist()
                screenshot("real-$orientation-series-gallery.png")
                assertNoWebView()
                closeOverlay(absentText = "设为头图")
            }
        }
        assertTrue("真实 TMDB 模式不应调用本地 fixture。", fixture.paths.isEmpty())
    }

    private fun assertConfiguredArtworkDecodes(label: String, url: String) {
        assertTrue("$label 未返回有效图片地址。", url.isNotBlank())
        val context = instrumentation.targetContext
        val result = try {
            runBlocking {
                withTimeout(30_000) {
                    SingletonImageLoader.get(context).execute(ImageRequest.Builder(context)
                        .data(url).size(1280)
                        .memoryCachePolicy(CachePolicy.DISABLED).diskCachePolicy(CachePolicy.DISABLED)
                        .build())
                }
            }
        } catch (failure: Exception) {
            // Proxy URLs can contain private configuration. Do not include requests or raw errors.
            throw AssertionError("$label 实际图片请求未完成：${failure.javaClass.simpleName}。")
        }
        val failureKind = (result as? ErrorResult)?.throwable?.javaClass?.simpleName ?: "unknown"
        assertTrue("$label 实际图片解码失败：$failureKind。请检查已配置的图片代理与网络。", result is SuccessResult)
        val image = (result as SuccessResult).image
        assertTrue("$label 返回空图片。", image.width > 0 && image.height > 0)
        progress("$label decoded ${image.width}x${image.height}; source=${result.dataSource}")
    }

    private fun show(
        movie: Boolean, landscape: Boolean, mediaId: Int? = null, vodRef: TmdbVodRef? = null,
        actions: List<TmdbAction> = emptyList(), trailers: List<ImdbTrailer>? = null,
        navigationOverlay: Boolean = false, awaitLoaded: Boolean = true,
    ) {
        setOrientation(landscape)
        if (realArtworkMode) configureTransparentSystemBars()
        val id = mediaId ?: if (movie) fixture.movieId else fixture.tvId
        main {
            lastArtwork = PortraitSheetArtwork()
            sourceIndex = 0
            vm.start(id, movie, null)
            navigationRoute = if (navigationOverlay && realArtworkMode) TmdbRoute.Detail(id, movie, vodRef) else null
            navigationForward = true
            navigationFullscreen = false
            shown = true
        }
        val episodes = (1..24).map { Episode("第${it}集", "fixture:$it") }
        val sources = listOf(PlaySource("主线路", episodes), PlaySource("备用线路", episodes))
        val content: @Composable () -> Unit = {
            KoreplayTheme(ThemeConfig(uiStyle = UiStyle.CLASSIC)) {
                Style2Typography {
                    val detailPage: @Composable () -> Unit = {
                        TmdbStyle2Page(
                            tmdbId = id, isMovie = movie, vm = vm, vodRef = vodRef, canShowEpisodes = !movie,
                            preview = if (movie) null else TmdbPreviewPlayback(sources, sourceIndex, 1, (1..24).associateWith { it - 1 }, 17,
                                selectSource = { sourceIndex = it }, play = { playedEpisode.set(it) }),
                            actions = actions, onPlay = { playRequests.incrementAndGet() }, onBack = {
                                backRequests.incrementAndGet()
                                if (navigationOverlay) { navigationForward = false; navigationRoute = null }
                            }, onOpenItem = { item, isMovie -> openedItem = item to isMovie },
                            onOpenEditMatch = { editMatchRequests.incrementAndGet() }, onEpisodes = { episodesRequests.incrementAndGet() }, onOpenPerson = {},
                            trailers = trailers ?: if (realArtworkMode) emptyList() else listOf(ImdbTrailer("vi-native-fixture", "", "本地预告片", null, 125)),
                            onTrailer = { openedTrailer = it.videoId }, previewEnabled = previewEnabled, onSkip = null, onAction = { actionRequests += it.id },
                            onArtwork = { lastArtwork = it; artworkFrames += ArtworkFrame(SystemClock.uptimeMillis(), it) }, landscape = landscape,
                        )
                    }
                    if (shown) {
                        if (navigationOverlay) {
                            if (navigationFullscreen) HideSystemBars()
                            TmdbNavigationOverlay(navigationRoute, navigationForward) {
                                val liveInsets = WindowInsets.safeDrawing
                                val density = LocalDensity.current
                                Box(Modifier.fillMaxSize().testTag("tmdb-style2-navigation-page").drawWithContent {
                                    val requestedFrame = navigationFrameTick
                                    drawContent()
                                    navigationRecorder?.record(liveInsets.getTop(density), requestedFrame)
                                }) { detailPage() }
                            }
                        } else Box(Modifier.fillMaxSize()) { detailPage() }
                    }
                }
            }
        }
        if (realArtworkMode) {
            // Setting Activity content directly permits a fresh composition after real rotation.
            compose.activityRule.scenario.onActivity { it.setContent(content = content) }
        } else {
            compose.setContent(content)
        }
        if (awaitLoaded) {
            compose.waitUntil(if (realArtworkMode) 30_000 else 10_000) { !vm.state.value.loading }
            if (realArtworkMode) assertTrue("真实 TMDB 详情加载失败，请检查已配置的访问令牌、API 代理与网络。", vm.state.value.error.isEmpty())
            else assertEquals("Fixture TMDB loading failed", "", vm.state.value.error)
        }
    }

    private fun configureTransparentSystemBars() = main {
        // Mirror MainActivity's edge-to-edge host; direct Page tests do not install it.
        compose.activity.enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        WindowCompat.getInsetsController(compose.activity.window, compose.activity.window.decorView)
            .show(WindowInsetsCompat.Type.systemBars())
    }

    private fun setOrientation(landscape: Boolean) {
        val expected = if (landscape) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
        compose.activityRule.scenario.onActivity {
            it.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == expected }
        compose.activityRule.scenario.onActivity { AutoSize.cancelAdapt(it) }
    }

    private data class NativeSystemBars(
        val statusVisible: Boolean, val navigationVisible: Boolean, val statusTop: Int, val navigationAvailable: Boolean,
    ) {
        val hidden: Boolean get() = !statusVisible && !navigationVisible
    }

    private data class NativeNavigationFrame(
        val time: Long, val requestedFrame: Int, val phase: String, val bars: NativeSystemBars, val observedSafeTop: Int,
        val back: Rect, val hero: Rect, val overview: Rect, val pageWidth: Int, val pageHeight: Int,
    )

    /** Records actual drawn frames, including the first one, without idling past the inset animation. */
    private inner class NativeNavigationRecorder(private val root: ViewRootForTest) {
        @Volatile var phase = "prepared"
        val frames = CopyOnWriteArrayList<NativeNavigationFrame>()

        fun record(observedSafeTop: Int, requestedFrame: Int) {
            val nodes = root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
                .filter { it.layoutInfo.isPlaced }
            fun tagged(tag: String) = nodes.firstOrNull {
                it.config.contains(SemanticsProperties.TestTag) && it.config[SemanticsProperties.TestTag] == tag
            }
            val page = tagged("tmdb-style2-navigation-page") ?: return
            val pager = tagged("tmdb-style2-hero-pager") ?: return
            val back = nodes.firstOrNull {
                it.config.contains(SemanticsProperties.ContentDescription) &&
                    "返回" in it.config[SemanticsProperties.ContentDescription]
            } ?: return
            val overview = nodes.firstOrNull {
                it.config.contains(SemanticsProperties.Text) &&
                    it.config[SemanticsProperties.Text].any { text -> text.text == movieOverview }
            } ?: return
            // positionInRoot + size stays unclipped while the real navigation transition moves
            // sideways; subtracting the page origin excludes that intended horizontal motion.
            fun relative(node: SemanticsNode): Rect {
                val position = node.positionInRoot - page.positionInRoot
                return Rect(position.x, position.y, position.x + node.size.width, position.y + node.size.height)
            }
            val insets = checkNotNull(ViewCompat.getRootWindowInsets(compose.activity.window.decorView))
            frames += NativeNavigationFrame(SystemClock.uptimeMillis(), requestedFrame, phase, nativeSystemBars(insets), observedSafeTop,
                relative(back), relative(pager), relative(overview), page.size.width, page.size.height)
        }

        fun save() {
            val output = File(instrumentation.targetContext.filesDir, "style2-native-acceptance/landscape-navigation-system-bars.csv")
            check(output.parentFile!!.mkdirs() || output.parentFile!!.isDirectory)
            output.bufferedWriter().use { writer ->
                writer.appendLine("time,requestedFrame,phase,statusVisible,navigationVisible,statusTop,safeTop,backLeft,backTop,heroLeft,heroTop,heroWidth,heroHeight,overviewLeft,overviewTop,pageWidth,pageHeight")
                frames.forEach { frame -> writer.appendLine(listOf(frame.time, frame.requestedFrame, frame.phase, frame.bars.statusVisible,
                    frame.bars.navigationVisible, frame.bars.statusTop, frame.observedSafeTop, frame.back.left, frame.back.top,
                    frame.hero.left, frame.hero.top, frame.hero.width, frame.hero.height, frame.overview.left, frame.overview.top,
                    frame.pageWidth, frame.pageHeight).joinToString(",")) }
            }
            progress("navigation frame log saved: ${output.absolutePath}; frames=${frames.size}")
        }
    }

    private fun findComposeRoot(): ViewRootForTest {
        fun find(view: View): ViewRootForTest? {
            if (view is ViewRootForTest) return view
            if (view is ViewGroup) repeat(view.childCount) { find(view.getChildAt(it))?.let { root -> return root } }
            return null
        }
        return checkNotNull(find(compose.activity.window.decorView)) { "Native navigation needs a real attached Compose root" }
    }

    private fun nativeSystemBars(insets: WindowInsetsCompat): NativeSystemBars {
        val navigation = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())
        return NativeSystemBars(
            insets.isVisible(WindowInsetsCompat.Type.statusBars()),
            insets.isVisible(WindowInsetsCompat.Type.navigationBars()),
            insets.getInsets(WindowInsetsCompat.Type.statusBars()).top,
            navigation.left > 0 || navigation.top > 0 || navigation.right > 0 || navigation.bottom > 0,
        )
    }

    private fun systemBars(): NativeSystemBars {
        lateinit var result: NativeSystemBars
        main { result = nativeSystemBars(checkNotNull(ViewCompat.getRootWindowInsets(compose.activity.window.decorView))) }
        return result
    }

    private fun awaitNavigationBars(label: String, condition: () -> Boolean) {
        try { compose.waitUntil(5_000, condition) }
        catch (failure: Throwable) {
            throw AssertionError("$label；${nativeWindowDiagnostics()}", failure)
        }
    }

    private fun nativeWindowDiagnostics(): String {
        var result = ""
        main {
            val window = compose.activity.window
            val decor = window.decorView
            val insets = ViewCompat.getRootWindowInsets(decor)
            result = "focus=${decor.hasWindowFocus()}, attached=${decor.isAttachedToWindow}, " +
                "window=${decor.width}x${decor.height}, flags=${window.attributes.flags}, ui=${decor.systemUiVisibility}, " +
                "bars=${insets?.let(::nativeSystemBars)}, " +
                "statusIgnoringVisibility=${insets?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars())}, " +
                "navigationIgnoringVisibility=${insets?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())}, " +
                "displayCutout=${insets?.displayCutout}"
        }
        return result
    }

    private fun pumpNavigationUntil(timeoutMs: Long, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        do {
            compose.mainClock.advanceTimeByFrame()
            main {
                // Dirty the test draw modifier even when an animated graphics layer can reuse
                // its display list. This observes each requested real frame without relayout.
                navigationFrameTick++
                compose.activity.window.decorView.invalidate()
            }
            // The platform owns WindowInsets animation time. Yield a real frame instead of
            // advancing the Compose clock straight past the visible-to-hidden transition.
            SystemClock.sleep(16)
            if (condition()) return
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("Native navigation condition timed out; bars=${systemBars()}, lastFrame=${navigationRecorder?.frames?.lastOrNull()}")
    }

    private fun pumpNavigationFor(durationMs: Long) {
        val deadline = SystemClock.uptimeMillis() + durationMs
        pumpNavigationUntil(durationMs + 2_000) { SystemClock.uptimeMillis() >= deadline }
    }

    private fun assertVisibleNavigationBars(frames: List<NativeNavigationFrame>, initial: NativeSystemBars, label: String) {
        assertTrue("$label 没有采集到实际绘制帧。", frames.isNotEmpty())
        frames.forEach { frame ->
            assertTrue("$label 不能隐藏状态栏时间和电量，或改变平台原有导航栏状态：$frame",
                frame.bars.statusVisible && frame.bars.statusTop > 0 &&
                    frame.bars.navigationVisible == initial.navigationVisible)
        }
        progress("$label status bar stayed visible across ${frames.size} actual frames")
    }

    @Suppress("DEPRECATION")
    private fun assertArtworkUnderTransparentStatusBar(statusTop: Int) {
        main {
            val window = compose.activity.window
            assertEquals("海报上方的状态栏背景必须透明。", android.graphics.Color.TRANSPARENT, window.statusBarColor)
            if (Build.VERSION.SDK_INT >= 29) assertFalse("状态栏不能额外绘制系统对比色遮罩。", window.isStatusBarContrastEnforced)
            assertFalse("深色海报上的状态栏时间和电量应使用浅色图标。",
                WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars)
        }
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            saveNativeScreenshot(bitmap, "landscape-navigation-status-artwork.png")
            val topY = (statusTop / 2).coerceIn(1, bitmap.height - 2)
            val belowY = (statusTop + 6).coerceAtMost(bitmap.height - 1)
            fun channels(color: Int) = listOf((color ushr 16) and 255, (color ushr 8) and 255, color and 255)
            val continuity = listOf(.45f, .55f, .65f).map { fraction ->
                val x = (bitmap.width * fraction).toInt().coerceIn(0, bitmap.width - 1)
                val top = channels(bitmap.getPixel(x, topY))
                val below = channels(bitmap.getPixel(x, belowY))
                // Sample away from clock/icons and app buttons. The fixture's backdrop
                // continues through this region; an opaque status strip breaks the seam.
                assertTrue("状态栏透明区域必须实际显示海报颜色，不能是一条空黑边：top=$top", top.max() >= 25)
                top.zip(below).sumOf { (a, b) -> abs(a - b) } / 3f
            }
            assertTrue("状态栏与下面海报应连续绘制，不能出现独立实色栏：$continuity", continuity.sorted()[1] < 36f)
            progress("transparent status artwork continuity=$continuity")
        } finally { bitmap.recycle() }
    }

    private fun assertStableNavigationGeometry(frames: List<NativeNavigationFrame>, reference: NativeNavigationFrame, label: String) {
        assertTrue("$label 没有采集到真实绘制帧。", frames.isNotEmpty())
        fun sameRect(actual: Rect, expected: Rect) = abs(actual.left - expected.left) <= 1.1f &&
            abs(actual.top - expected.top) <= 1.1f && abs(actual.width - expected.width) <= 1.1f && abs(actual.height - expected.height) <= 1.1f
        frames.forEach { frame ->
            assertTrue("$label 时按钮或主视觉发生跳动：reference=$reference; frame=$frame",
                frame.pageWidth == reference.pageWidth && frame.pageHeight == reference.pageHeight &&
                    sameRect(frame.back, reference.back) && sameRect(frame.hero, reference.hero) && sameRect(frame.overview, reference.overview))
        }
        progress("$label stable across ${frames.size} actual frames; safeTop=${frames.minOf { it.observedSafeTop }}..${frames.maxOf { it.observedSafeTop }}")
    }

    private fun awaitText(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun players(): List<VideoView<*>> {
        val result = mutableListOf<VideoView<*>>()
        fun visit(view: View) {
            if (view is VideoView<*>) result += view
            else if (view is ViewGroup) repeat(view.childCount) { visit(view.getChildAt(it)) }
        }
        main { visit(compose.activity.window.decorView) }
        return result
    }

    /** Read decoder state on its owning thread rather than inferring playback from a poster. */
    private fun waitForPlayer(timeoutMs: Long, condition: (List<VideoView<*>>) -> Boolean) {
        compose.waitUntil(timeoutMs) {
            val current = players()
            var matched = false
            main { matched = condition(current) }
            matched
        }
    }

    private fun assertPlayer(message: String, condition: () -> Boolean) {
        main { assertTrue(message, condition()) }
    }

    private fun revealOnPage(target: SemanticsNodeInteraction): SemanticsNodeInteraction {
        // performScrollTo only reaches the nearest scroll parent. For rail items that is the
        // horizontal LazyRow, so explicitly move the page's vertical viewport as well.
        target.performScrollTo()
        val page = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        repeat(16) { attempt ->
            val viewport = page.fetchSemanticsNode().boundsInRoot
            val node = target.fetchSemanticsNode()
            val centerY = node.positionInRoot.y + node.size.height / 2f
            // A sliver of a rail can count as displayed while its click center is still offscreen.
            val clickCenterVisible = centerY >= viewport.top && centerY <= viewport.bottom
            if (target.isDisplayed() && clickCenterVisible) return target.assertIsDisplayed()
            val delta = (centerY - viewport.center.y).coerceIn(-viewport.height * .8f, viewport.height * .8f)
            check(abs(delta) > 1f) { "Target is hidden despite an aligned page viewport: $node" }
            val range = page.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
            progress("reveal attempt ${attempt + 1}: targetY=$centerY, viewport=$viewport, scroll=${range.value()}/${range.maxValue()}, delta=$delta")
            page.performSemanticsAction(SemanticsActions.ScrollBy) { scrollBy -> scrollBy(0f, delta) }
        }
        throw AssertionError("Target did not enter the vertical page viewport after 16 bounded scrolls: ${target.fetchSemanticsNode()}")
    }

    private fun closeOverlay(scrollToButton: Boolean = false, absentText: String? = null) {
        progress("dismiss: locating close button")
        val button = compose.onNodeWithContentDescription("关闭")
        if (scrollToButton) button.performScrollTo()
        progress("dismiss: clicking visible close button")
        button.assertIsDisplayed().performClick()
        progress("dismiss: waiting for sheet/dialog removal")
        compose.waitForIdle()
        absentText?.let { compose.onNodeWithText(it).assertDoesNotExist() }
        progress("dismiss: completed")
    }

    private fun assertNoWebView() {
        progress("native window assertion: begin")
        compose.runOnIdle {
            val roots = if (Build.VERSION.SDK_INT >= 29) WindowInspector.getGlobalWindowViews() else listOf(compose.activity.window.decorView)
            fun containsWebView(view: View): Boolean = view is WebView ||
                (view is ViewGroup && (0 until view.childCount).any { containsWebView(view.getChildAt(it)) })
            assertFalse("Style two must render every page and overlay without WebView", roots.any(::containsWebView))
        }
        progress("native window assertion: end")
    }

    private fun screenshot(name: String) {
        progress("screenshot $name: waiting for idle")
        compose.waitForIdle()
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try { saveNativeScreenshot(bitmap, name) }
        finally { bitmap.recycle() }
    }

    private fun saveNativeScreenshot(bitmap: Bitmap, name: String) {
        val output = File(instrumentation.targetContext.filesDir, "style2-native-acceptance/$name")
        check(output.parentFile!!.mkdirs() || output.parentFile!!.isDirectory)
        output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        progress("screenshot saved: ${output.absolutePath}")
    }

    private fun stage(name: String, action: () -> Unit) {
        currentStage = name
        val started = SystemClock.uptimeMillis()
        progress("BEGIN")
        try {
            action()
            progress("END after ${SystemClock.uptimeMillis() - started}ms")
        } catch (failure: Throwable) {
            progress("FAIL after ${SystemClock.uptimeMillis() - started}ms; ${fixture.diagnostics()}", failure)
            throw failure
        }
    }

    private fun progress(message: String, failure: Throwable? = null) {
        val line = "${SystemClock.uptimeMillis()} [$currentStage] $message"
        if (failure == null) Log.i("TmdbStyle2NativeUi", line) else Log.e("TmdbStyle2NativeUi", line, failure)
        // Keep the last successful step accessible even when the runner only returns an Espresso stack.
        runCatching {
            val output = File(instrumentation.targetContext.filesDir, "style2-native-acceptance/test-stages.log")
            check(output.parentFile!!.mkdirs() || output.parentFile!!.isDirectory)
            output.appendText("$line\n" + (failure?.let { Log.getStackTraceString(it) + "\n" } ?: ""))
        }
    }

    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)

    private inner class NativeTmdbFixture : AutoCloseable {
        val movieId = Random.nextInt(1_000_000_000, 1_500_000_000)
        val tvId = movieId + 1
        val personId = movieId + 2
        val recommendedId = movieId + 3
        private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val baseUrl = "http://127.0.0.1:${socket.localPort}"
        val paths = CopyOnWriteArrayList<String>()
        val requests = CopyOnWriteArrayList<Uri>()
        val imageCompletedAt = ConcurrentHashMap<String, Long>()
        @Volatile var colorTimingMode = false
        @Volatile var holdBackdrop = false
        val releaseBackdrop = CountDownLatch(1)
        @Volatile var holdDetail = false
        val releaseDetail = CountDownLatch(1)
        private val activePaths = CopyOnWriteArrayList<String>()
        private val failedRequests = CopyOnWriteArrayList<String>()
        private val completedRequests = AtomicInteger(0)
        private val workers = Executors.newCachedThreadPool { task -> Thread(task, "native-tmdb-fixture").apply { isDaemon = true } }
        private val pictures = mapOf(
            "poster" to artwork(600, 900, 0xff284655.toInt()),
            "backdrop" to artwork(960, 540, 0xff38594c.toInt()),
            "logo" to artwork(640, 180, 0xffb6ced9.toInt()),
            "profile" to artwork(185, 278, 0xff544b63.toInt()),
        )
        private val timingPictures by lazy { mapOf(
            "poster" to colorArtwork(600, 900, 0xff2056ac.toInt(), redOrnament = true),
            "backdrop" to colorArtwork(960, 540, 0xff2c9a40.toInt()),
            "backdrop2" to colorArtwork(960, 540, 0xffb82b26.toInt()),
        ) }
        private val acceptor = thread(name = "native-tmdb-acceptor", isDaemon = true) {
            while (!socket.isClosed) {
                val connection = try { socket.accept() } catch (_: Exception) { break }
                workers.execute {
                    var requestPath: String? = null
                    try { connection.use { peer ->
                        peer.soTimeout = 5_000
                        val reader = peer.getInputStream().bufferedReader()
                        val requestLine = reader.readLine() ?: return@use
                        val uri = Uri.parse("http://localhost" + requestLine.split(' ')[1])
                        while (!reader.readLine().isNullOrBlank()) Unit
                        val path = uri.path.orEmpty()
                        requestPath = path
                        paths += path
                        requests += uri
                        activePaths += path
                        // Detail and append_to_response supplements share this path. Hold both
                        // so an early supplement cannot replace the known-title loading state.
                        if (holdDetail && (path == "/3/movie/$movieId" || path == "/3/tv/$tvId")) {
                            check(releaseDetail.await(20, TimeUnit.SECONDS)) { "Held detail was not released" }
                        }
                        val image = if (path.startsWith("/t/p/")) {
                            if (colorTimingMode) {
                                if (holdBackdrop && path.endsWith("/fixture-backdrop.png")) check(releaseBackdrop.await(12, TimeUnit.SECONDS)) { "Held artwork was not released" }
                                when {
                                    path.contains("backdrop2") -> timingPictures.getValue("backdrop2")
                                    path.contains("backdrop") -> timingPictures.getValue("backdrop")
                                    path.contains("poster") -> timingPictures.getValue("poster")
                                    else -> pictures.entries.firstOrNull { path.contains(it.key) }?.value ?: pictures.getValue("backdrop")
                                }
                            } else pictures.entries.firstOrNull { path.contains(it.key) }?.value ?: pictures.getValue("backdrop")
                        } else null
                        val body = image ?: response(uri).toString().toByteArray(Charsets.UTF_8)
                        val type = if (image == null) "application/json; charset=utf-8" else "image/png"
                        peer.getOutputStream().apply {
                            write("HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                            write(body); flush()
                        }
                        completedRequests.incrementAndGet()
                        if (image != null) imageCompletedAt[path] = SystemClock.uptimeMillis()
                    } } catch (failure: Exception) {
                        // A cancelled artwork request may close its socket; retain it for idle-failure diagnosis.
                        failedRequests += "${requestPath ?: "<request>"}: ${failure.javaClass.simpleName}: ${failure.message}"
                    } finally { requestPath?.let { activePaths.remove(it) } }
                }
            }
        }

        fun diagnostics(): String = "fixture requests=${paths.size}, completed=${completedRequests.get()}, " +
            "active=$activePaths, failures=$failedRequests, recent=${paths.takeLast(18)}"

        private fun response(uri: Uri): JSONObject {
            val path = uri.path.orEmpty()
            return when {
            path == "/3/movie/$movieId" -> media(movieId, true)
            path == "/3/tv/$tvId" -> media(tvId, false)
            // TMDB applies language filtering to images even when callers expected all languages.
            // This reproduces the old network layer silently injecting language=zh-CN.
            path.endsWith("/images") && uri.getQueryParameter("language") != null &&
                uri.getQueryParameter("include_image_language") == null ->
                JSONObject().put("backdrops", JSONArray()).put("posters", JSONArray()).put("logos", JSONArray())
            path.endsWith("/images") -> images(allLanguages = true)
            path.endsWith("/credits") -> credits()
            path.endsWith("/aggregate_credits") -> JSONObject().put("cast", JSONArray().put(person().put("roles", JSONArray().put(JSONObject().put("character", "主角")))))
            path == "/3/tv/$tvId/season/1" -> season(1, 24)
            path == "/3/tv/$tvId/season/2" -> season(2, 2)
            path == "/3/person/$personId" -> person().put("birthday", "1990-01-02").put("known_for_department", "Acting")
                .put("place_of_birth", "中国香港").put("biography", "这是一份通过本地接口加载的演员资料。")
            path == "/3/person/$personId/combined_credits" -> JSONObject().put("cast", JSONArray().put(work(recommendedId, "演员代表作").put("media_type", "movie").put("popularity", 20)))
            path.endsWith("/recommendations") -> JSONObject().put("results", JSONArray().put(work(recommendedId, "推荐作品")))
            path.endsWith("/similar") -> JSONObject().put("results", JSONArray().put(work(recommendedId, "推荐作品")).put(work(recommendedId + 1, "另一部相似作品")))
            else -> JSONObject()
            }
        }

        private fun media(id: Int, movie: Boolean): JSONObject = JSONObject().put("id", id)
            .put(if (movie) "title" else "name", if (movie) "原生验收电影" else "原生验收剧集")
            .put(if (movie) "original_title" else "original_name", if (movie) "Native Fixture Film" else "Native Fixture Series")
            .put("overview", if (movie) movieOverview else "剧集简介：跟随主人公完成二十四段旅程。")
            .put("poster_path", "/fixture-poster.png").put("backdrop_path", "/fixture-backdrop.png")
            .put("vote_average", 8.2).put("vote_count", 1234).put("runtime", 125)
            .put("episode_run_time", JSONArray().put(45)).put("release_date", "2026-01-01").put("first_air_date", "2026-01-01")
            .put("status", if (movie) "Released" else "Returning Series").put("origin_country", JSONArray().put("CN"))
            .put("genres", JSONArray().put(JSONObject().put("id", 12).put("name", "冒险")).put(JSONObject().put("id", 18).put("name", "剧情")))
            .put("production_companies", JSONArray().put(JSONObject().put("id", 123).put("name", "本地制片厂")))
            .put("number_of_seasons", 2).put("number_of_episodes", 26)
            .put("seasons", JSONArray().put(JSONObject().put("season_number", 0).put("name", "特别篇").put("episode_count", 1))
                .put(JSONObject().put("season_number", 1).put("name", "第一季").put("episode_count", 24))
                .put(JSONObject().put("season_number", 2).put("name", "第二季").put("episode_count", 2)))
            .put("credits", credits()).put("images", images())
            .put("aggregate_credits", JSONObject().put("cast", JSONArray().put(person().put("roles", JSONArray().put(JSONObject().put("character", "主角"))))))
            .put("release_dates", JSONObject().put("results", JSONArray().put(JSONObject().put("iso_3166_1", "US").put("release_dates", JSONArray().put(JSONObject().put("certification", "PG-13"))))))
            .put("recommendations", JSONObject().put("results", JSONArray().put(work(recommendedId, "推荐作品"))))
            .put("similar", JSONObject().put("results", JSONArray().put(work(recommendedId, "推荐作品")).put(work(recommendedId + 1, "另一部相似作品"))))

        private fun credits() = JSONObject().put("cast", JSONArray().put(person().put("character", "主角"))).put("crew", JSONArray())
        private fun person() = JSONObject().put("id", personId).put("name", "测试演员").put("profile_path", "/fixture-profile.png")
        private fun work(id: Int, title: String) = JSONObject().put("id", id).put("title", title).put("name", title)
            .put("poster_path", "/fixture-poster.png").put("backdrop_path", "/fixture-backdrop.png")
            .put("vote_average", 8.4).put("release_date", "2025-04-03").put("overview", "这是一段相似作品简介，用于验证海报旁的标题、年份和评分。")
        private fun images(allLanguages: Boolean = false) = JSONObject()
            .put("posters", JSONArray().put(image("/fixture-poster.png", 600, 900)).put(image("/fixture-poster2.png", 600, 900)))
            .put("backdrops", JSONArray().put(image("/fixture-backdrop.png", 960, 540)).put(image("/fixture-backdrop2.png", 960, 540)).apply {
                // The standalone all-language endpoint includes a French image that the
                // language-filtered append_to_response supplement deliberately omits.
                if (allLanguages) put(image("/fixture-backdrop-fr.png", 960, 540).put("iso_639_1", "fr"))
            })
            .put("logos", JSONArray().put(image("/fixture-logo.png", 640, 180).put("iso_639_1", "zh")))
        private fun image(path: String, width: Int, height: Int) = JSONObject().put("file_path", path).put("width", width).put("height", height)
            .put("aspect_ratio", width.toDouble() / height).put("vote_average", 8).put("iso_639_1", JSONObject.NULL)
        private fun season(number: Int, count: Int) = JSONObject().put("id", movieId + number + 20).put("season_number", number).put("name", if (number == 1) "第一季" else "第二季")
            .put("episodes", JSONArray((1..count).map { episode -> JSONObject().put("id", number * 1000 + episode)
                .put("season_number", number).put("episode_number", episode).put("name", if (number == 2) if (episode == 1) "第二季开场" else "第二季结局" else "第${episode}集标题")
                .put("overview", "这是第${episode}集的故事简介。").put("runtime", 45).put("air_date", "2026-01-01")
                .put("still_path", "/fixture-backdrop.png") }))

        private fun artwork(width: Int, height: Int, color: Int): ByteArray {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            return try {
                val canvas = Canvas(bitmap)
                canvas.drawColor(color)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xff7696a6.toInt() }
                canvas.drawCircle(width * .65f, height * .32f, width * .22f, paint)
                paint.color = 0xff203540.toInt()
                canvas.drawRect(0f, height * .68f, width.toFloat(), height.toFloat(), paint)
                ByteArrayOutputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)); it.toByteArray() }
            } finally { bitmap.recycle() }
        }

        private fun colorArtwork(width: Int, height: Int, color: Int, redOrnament: Boolean = false): ByteArray {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            return try {
                val canvas = Canvas(bitmap)
                canvas.drawColor(color)
                if (redOrnament) canvas.drawCircle(width * .5f, height * .20f, width * .20f, Paint().apply { this.color = 0xffff0000.toInt() })
                ByteArrayOutputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)); it.toByteArray() }
            } finally { bitmap.recycle() }
        }

        override fun close() {
            releaseBackdrop.countDown()
            releaseDetail.countDown()
            socket.close(); acceptor.join(1_000); workers.shutdownNow(); workers.awaitTermination(1, TimeUnit.SECONDS)
        }
    }
}
