package com.github.tvbox.osc.mobile.ui.tmdb

import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.TmdbDetailWithPlay
import com.github.tvbox.osc.mobile.ui.TmdbRoute
import com.github.tvbox.osc.mobile.ui.theme.KoreplayTheme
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
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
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
            // Keep the action row visible in portrait as well as landscape test activities.
            TmdbStore.style2Enabled = true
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

    @Test fun asynchronouslyLoadedEpisodesAppearWithoutPressingPlay() {
        val detail = server.enqueue("/a", "a", payload("a", "A"))
        val first = detailRoute(sourceA, "a")
        val vm = prepareUnboundViewModel(first)
        show(first)

        detail.awaitStarted()
        compose.onNode(episodeButton).assertDoesNotExist()
        detail.release()
        awaitLoaded(vm, "A")

        // No tap, scroll, route change, or metadata update may force the parent to recompose.
        compose.onNode(episodeButton).assertIsDisplayed().performClick()
        compose.onNodeWithText("A-main").assertIsDisplayed()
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
        compose.onNode(episodeButton).performClick()
        compose.onNodeWithText("A-main").assertIsDisplayed()

        compose.runOnIdle { route.value = next }
        // Advance the pending recomposition/effects before blocking on the HTTP worker.
        compose.waitForIdle()
        nextDetail.awaitStarted()
        compose.onNodeWithText("A-main").assertDoesNotExist()
        compose.onNodeWithText("A-main-opening").assertDoesNotExist()
        compose.onNode(episodeButton).assertDoesNotExist()

        nextDetail.release()
        awaitLoaded(nextVm, "B")
        compose.onNode(episodeButton).assertIsDisplayed().performClick()
        compose.onNodeWithText("B-main").assertIsDisplayed()
        compose.onNodeWithText("B-main-opening").assertIsDisplayed()
        compose.onNodeWithText("A-main").assertDoesNotExist()
        compose.onNodeWithText("A-main-opening").assertDoesNotExist()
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

    private fun show(initial: TmdbRoute.Detail) {
        route.value = initial
        compose.setContent {
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                KoreplayTheme {
                    val current = route.value
                    if (current != null) {
                        TmdbDetailWithPlay(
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
                            val gate = replies["${uri.path}:${uri.getQueryParameter("ids")}"] ?: return@execute
                            gate.started.countDown()
                            gate.awaitRelease()
                            val bytes = gate.body.toByteArray(Charsets.UTF_8)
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
