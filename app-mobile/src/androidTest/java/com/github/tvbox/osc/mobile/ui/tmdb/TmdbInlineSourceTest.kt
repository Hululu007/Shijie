package com.github.tvbox.osc.mobile.ui.tmdb

import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.data.QualityItem
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.viewmodel.SourceViewModel
import com.lzy.okgo.OkGo
import com.orhanobut.hawk.Hawk
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Real source parsing with local, gated responses; no TMDB service or player is contacted. */
class TmdbInlineSourceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val store = ViewModelStore()
    private lateinit var vm: TmdbDetailViewModel
    private lateinit var server: FixtureServer
    private lateinit var sources: MutableMap<String, SourceBean>
    private lateinit var sourceA: String
    private lateinit var sourceB: String
    private var previousIntegration: Boolean? = null
    private var previousInlinePlayback: Boolean? = null

    @Before fun setUp() {
        server = FixtureServer()
        sourceA = "tmdb-inline-a-${server.port}"
        sourceB = "tmdb-inline-b-${server.port}"
        main {
            previousIntegration = Hawk.get<Boolean?>("tmdbIntegrationEnabled", null)
            previousInlinePlayback = Hawk.get<Boolean?>("tmdbDisableDetailJump", null)
            TmdbStore.integrationEnabled = true
            TmdbStore.inlinePlaybackEnabled = true
            val field = ApiConfig::class.java.getDeclaredField("sourceBeanList").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            sources = field.get(ApiConfig.get()) as MutableMap<String, SourceBean>
            listOf(sourceA to "/a", sourceB to "/b").forEach { (sourceKey, path) ->
                sources[sourceKey] = SourceBean().apply {
                    key = sourceKey
                    name = "TMDB 内联测试站源 $path"
                    type = 4
                    api = "http://127.0.0.1:${server.port}$path"
                    ext = ""
                }
            }
            vm = ViewModelProvider(store, ViewModelProvider.NewInstanceFactory())[TmdbDetailViewModel::class.java]
        }
    }

    @After fun tearDown() {
        main {
            store.clear()
            if (::sources.isInitialized) {
                sources.remove(sourceA)
                sources.remove(sourceB)
                SourceViewModel.clearSortCache(sourceA)
                SourceViewModel.clearSortCache(sourceB)
            }
            previousIntegration?.let { Hawk.put("tmdbIntegrationEnabled", it) }
                ?: Hawk.delete("tmdbIntegrationEnabled")
            previousInlinePlayback?.let { Hawk.put("tmdbDisableDetailJump", it) }
                ?: Hawk.delete("tmdbDisableDetailJump")
        }
        if (::server.isInitialized) server.close()
    }

    @Test fun sameTmdbSourceSwitchClearsLoadedStateBeforeNextDetailArrives() {
        server.enqueue("/a", "a", payload("a", "A"))
        val next = server.enqueue("/b", "b", payload("b", "B"), held = true)
        start(ref(sourceA, "a"))
        awaitLoaded("A")
        main {
            selectNonDefaultState()
            vm.start(tmdbId = 0, isMovie = false, vodRef = ref(sourceB, "b"))
            // Check synchronously: B has not been allowed to return its detail yet.
            assertCleared(loading = true)
        }
        next.awaitStarted()
        next.release()
        awaitLoaded("B")
        main {
            assertEquals(listOf("B-main", "B-backup"), vm.inline.value.sources.map { it.flag })
            assertEquals("B-backup-2", vm.inline.value.sources[1].episodes[1].name)
            assertEquals(0, vm.inline.value.sourceIndex)
            assertEquals(0, vm.inline.value.episodeIndex)
        }
    }

    @Test fun delayedPreviousSuccessCannotOverwriteNewSource() {
        val old = server.enqueue("/a", "a", payload("a", "A"), held = true)
        server.enqueue("/b", "b", payload("b", "B"))
        start(ref(sourceA, "a"))
        old.awaitStarted()
        start(ref(sourceB, "b"))
        awaitLoaded("B")

        old.release()
        drainResponse("/a", "a", old)
        main {
            assertFalse(vm.inline.value.loading)
            assertEquals("B", vm.inline.value.info?.name)
            assertEquals("B-main", vm.inline.value.sources.first().flag)
        }
    }

    @Test fun delayedPreviousEmptyResultCannotFinishNewSourceLoading() {
        val old = server.enqueue("/a", "a", "{\"list\":[]}", held = true)
        val next = server.enqueue("/b", "b", payload("b", "B"), held = true)
        start(ref(sourceA, "a"))
        old.awaitStarted()
        start(ref(sourceB, "b"))
        next.awaitStarted()

        old.release()
        drainResponse("/a", "a", old)
        main { assertCleared(loading = true) }
        next.release()
        awaitLoaded("B")
    }

    @Test fun sameSourceDifferentVodIdReloadsAndSameRefDoesNotDuplicate() {
        val firstRef = ref(sourceA, "a")
        val first = server.enqueue("/a", "a", payload("a", "A"), held = true)
        server.enqueue("/a", "a2", payload("a2", "A2"))
        start(firstRef)
        first.awaitStarted()
        main {
            vm.start(tmdbId = 0, isMovie = false, vodRef = firstRef)
            vm.loadInlineVod()
        }
        first.release()
        awaitLoaded("A")
        main {
            vm.start(tmdbId = 0, isMovie = false, vodRef = firstRef)
            vm.loadInlineVod()
            assertFalse(vm.inline.value.loading)
            assertEquals("A", vm.inline.value.info?.name)
        }
        start(ref(sourceA, "a2"))
        awaitLoaded("A2")
        assertEquals(1, server.requestCount("/a", "a"))
        assertEquals(1, server.requestCount("/a", "a2"))
    }

    @Test fun clearingVodRefDiscardsLoadedStateAndPendingResponse() {
        server.enqueue("/a", "a", payload("a", "A"))
        val next = server.enqueue("/b", "b", payload("b", "B"), held = true)
        start(ref(sourceA, "a"))
        awaitLoaded("A")
        main {
            selectNonDefaultState()
            vm.start(tmdbId = 0, isMovie = false, vodRef = null)
            assertCleared(loading = false)
        }
        start(ref(sourceB, "b"))
        next.awaitStarted()
        main {
            vm.start(tmdbId = 0, isMovie = false, vodRef = null)
            assertCleared(loading = false)
        }
        next.release()
        drainResponse("/b", "b", next)
        main {
            assertNull(vm.vodRef)
            assertCleared(loading = false)
        }
    }

    private fun selectNonDefaultState() {
        vm.selectInlineSource(1)
        vm.selectInlineEpisode(1)
        vm.setInlineQualities(listOf(
            QualityItem("高清", "file:///tmdb-inline/a-hd.mp4"),
            QualityItem("原画", "file:///tmdb-inline/a-original.mp4"),
        ))
        vm.selectInlineQuality(1)
        assertEquals(1, vm.inline.value.sourceIndex)
        assertEquals(1, vm.inline.value.episodeIndex)
        assertEquals(1, vm.inline.value.qualityIndex)
    }

    private fun assertCleared(loading: Boolean) {
        val state = vm.inline.value
        assertNull("Previous source detail must be discarded immediately", state.info)
        assertTrue("Previous source episodes must be discarded immediately", state.sources.isEmpty())
        assertTrue("Previous source qualities must be discarded immediately", state.qualities.isEmpty())
        assertEquals(0, state.sourceIndex)
        assertEquals(0, state.episodeIndex)
        assertEquals(0, state.qualityIndex)
        assertEquals(loading, state.loading)
        assertNull(vm.lastInlineRequest)
    }

    private fun start(ref: TmdbVodRef?) = main {
        // Zero deliberately disables metadata networking while retaining a shared TMDB identity.
        vm.start(tmdbId = 0, isMovie = false, vodRef = ref)
    }

    private fun ref(key: String, id: String) = TmdbVodRef(key, id, "同一部电视剧", "")

    private fun awaitLoaded(title: String) = awaitCondition("Detail for $title did not load") {
        !vm.inline.value.loading && vm.inline.value.info?.name == title && vm.inline.value.sources.isNotEmpty()
    }

    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun awaitCondition(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 8_000
        while (!condition() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(20)
        assertTrue(message, condition())
    }

    private fun drainResponse(path: String, id: String, gate: ReplyGate) {
        assertTrue("Fixture response did not finish", gate.sent.await(8, TimeUnit.SECONDS))
        // Drain only this local request, then its main-thread callback and parser work. B may remain blocked.
        val dispatcher = OkGo.getInstance().okHttpClient.dispatcher()
        awaitCondition("Previous HTTP request did not finish") {
            (dispatcher.runningCalls() + dispatcher.queuedCalls()).none { call ->
                val url = call.request().url()
                url.port() == server.port && url.encodedPath() == path && url.queryParameter("ids") == id
            }
        }
        instrumentation.waitForIdleSync()
        SourceViewModel.spThreadPool.submit {}.get(8, TimeUnit.SECONDS)
        instrumentation.waitForIdleSync()
    }

    private fun payload(id: String, title: String): String {
        val video = JSONObject().put("vod_id", id).put("vod_name", title)
            .put("type_name", "电视剧").put("vod_content", "$title 详情")
            .put("vod_play_from", "$title-main\$\$\$$title-backup")
            .put("vod_play_url", listOf("main", "backup").joinToString("\$\$\$") { line ->
                (1..2).joinToString("#") { episode ->
                    "$title-$line-$episode\$file:///tmdb-inline/$id-$line-$episode.mp4"
                }
            })
        return JSONObject().put("list", JSONArray().put(video)).put("page", 1).put("pagecount", 1).toString()
    }

    private class ReplyGate(val body: String, held: Boolean) {
        val started = CountDownLatch(1)
        val sent = CountDownLatch(1)
        private val released = CountDownLatch(if (held) 1 else 0)
        fun release() = released.countDown()
        fun awaitRelease() = check(released.await(15, TimeUnit.SECONDS)) { "Fixture was not released" }
        fun awaitStarted() = assertTrue("Expected source detail request was not received", started.await(8, TimeUnit.SECONDS))
    }

    private class FixtureServer : AutoCloseable {
        private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        private val workers = Executors.newCachedThreadPool()
        private val replies = ConcurrentHashMap<String, ReplyGate>()
        private val requests = CopyOnWriteArrayList<Uri>()
        val port get() = socket.localPort

        fun enqueue(path: String, id: String, body: String, held: Boolean = false): ReplyGate =
            ReplyGate(body, held).also { replies["$path:$id"] = it }

        fun requestCount(path: String, id: String) =
            requests.count { it.path == path && it.getQueryParameter("ids") == id }

        private val acceptor = thread(isDaemon = true, name = "tmdb-inline-fixture") {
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
                            requests += uri
                            val gate = replies["${uri.path}:${uri.getQueryParameter("ids")}"] ?: return@execute
                            gate.started.countDown()
                            gate.awaitRelease()
                            val bytes = gate.body.toByteArray(Charsets.UTF_8)
                            val output = it.getOutputStream()
                            output.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json; charset=utf-8\r\n" +
                                "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.UTF_8))
                            output.write(bytes)
                            output.flush()
                            gate.sent.countDown()
                        }
                    } catch (_: Exception) {
                        // Cancellation/teardown can close a request while its response is still held.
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
