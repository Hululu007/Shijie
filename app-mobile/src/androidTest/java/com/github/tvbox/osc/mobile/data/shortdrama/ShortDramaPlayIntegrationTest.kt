package com.github.tvbox.osc.mobile.data.shortdrama

import com.github.catvod.crawler.JarLoader
import com.github.catvod.crawler.Spider
import com.github.catvod.crawler.SpiderNull
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.util.WebSniffRules
import fi.iki.elonen.NanoHTTPD
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Exercises the real repository, resolver and WebView with only local source responses. */
class ShortDramaPlayIntegrationTest {
    private val sourceKey = "short-drama-play-${System.nanoTime()}"
    private val sourceField = ApiConfig::class.java.getDeclaredField("sourceBeanList").apply { isAccessible = true }
    private val loaderField = ApiConfig::class.java.getDeclaredField("jarLoader").apply { isAccessible = true }
    private val pyKeyField = ApiConfig::class.java.getDeclaredField("currentPyKey").apply { isAccessible = true }
    private val rulesField = WebSniffRules::class.java.getDeclaredField("current").apply { isAccessible = true }
    private lateinit var sources: MutableMap<String, SourceBean>
    private var savedSource: SourceBean? = null
    private var savedLoader: JarLoader? = null
    private var savedPyKey: Any? = null
    private var savedRules: WebSniffRules.Snapshot? = null
    private var configured = false
    private lateinit var server: NanoHTTPD
    private val baseUrl get() = "http://127.0.0.1:${server.listeningPort}"
    private val calls = ConcurrentLinkedQueue<Pair<String, String>>()
    private val requests = ConcurrentLinkedQueue<HttpRequest>()
    private val checkedVideos = ConcurrentLinkedQueue<String>()
    @Volatile private var playerResponse = ""
    @Volatile private var customVideoCheck = false

    private data class HttpRequest(val path: String, val query: String?, val headers: Map<String, String>)

    private val spider = object : Spider() {
        override fun playerContent(flag: String, id: String, vipFlags: List<String>?): String {
            calls.add(flag to id)
            return playerResponse
        }

        override fun manualVideoCheck(): Boolean = customVideoCheck

        override fun isVideoFormat(url: String): Boolean {
            checkedVideos.add(url)
            return customVideoCheck && url == "$baseUrl/opaque-ticket"
        }
    }

    @Before fun setUp() {
        server = object : NanoHTTPD("127.0.0.1", 0) {
            override fun serve(session: IHTTPSession): Response {
                requests.add(HttpRequest(session.uri, session.queryParameterString, session.headers.toMap()))
                return when (session.uri) {
                    "/parse" -> newFixedLengthResponse(Response.Status.OK, "application/json", JSONObject()
                        .put("url", "$baseUrl/watch").put("parse", 1).put("format", "mp4").toString())
                    "/watch" -> newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", """
                        <!doctype html><html><body><script>
                        window.startPlayback = function() {
                          fetch('/page-script-ran').then(function() {
                            fetch('/actual.mp4?ticket=resolved');
                          });
                        };
                        </script></body></html>
                    """.trimIndent())
                    "/manual-watch" -> newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", """
                        <!doctype html><html><body><script>
                        fetch('/decoy.mp4').then(function() {
                          setTimeout(function() { fetch('/opaque-ticket'); }, 200);
                        });
                        </script></body></html>
                    """.trimIndent())
                    else -> newFixedLengthResponse(Response.Status.OK,
                        if (session.uri.endsWith(".mp4")) "video/mp4" else "text/plain", "")
                }
            }
        }.apply { start(NanoHTTPD.SOCKET_READ_TIMEOUT, false) }
        val api = ApiConfig.get()
        @Suppress("UNCHECKED_CAST")
        val sourceMap = sourceField.get(api) as MutableMap<String, SourceBean>
        sources = sourceMap
        savedSource = sources[sourceKey]
        savedLoader = loaderField.get(api) as? JarLoader
        savedPyKey = pyKeyField.get(api)
        savedRules = WebSniffRules.snapshot()
        configured = true
        sources[sourceKey] = SourceBean().apply {
            key = sourceKey
            name = "Local short-drama fixture"
            type = 3
            this.api = "csp_ShortDramaFixture"
            header = JSONObject().put("X-Source", "source-header")
                .put("User-Agent", "ShortDramaFixture/1.0")
                .put("Referer", "$baseUrl/source-ref").toString()
        }
        loaderField.set(api, object : JarLoader() {
            override fun getSpider(key: String, api: String, ext: String, jar: String): Spider =
                if (key == sourceKey) spider else savedLoader?.getSpider(key, api, ext, jar) ?: SpiderNull()
        })
        WebSniffRules.load(null)
    }

    @After fun tearDown() {
        try {
            if (configured) {
                try {
                    ShortDramaRepository.invalidatePlayCache(sourceKey)
                } finally {
                    val api = ApiConfig.get()
                    if (savedSource == null) sources.remove(sourceKey) else sources[sourceKey] = savedSource!!
                    loaderField.set(api, savedLoader)
                    pyKeyField.set(api, savedPyKey)
                    rulesField.set(null, savedRules)
                }
            }
        } finally {
            if (::server.isInitialized) server.stop()
        }
    }

    @Test fun directPlaybackPreservesSignedQualitiesHeadersAndDanmaku() = runBlocking {
        val first = "$baseUrl/direct.mp4?token=a+b%2Fc\$d"
        val second = "$baseUrl/720.mp4"
        val danmaku = "$baseUrl/danmaku.xml"
        playerResponse = JSONObject().put("parse", 0)
            .put("url", JSONArray().put("1080P").put(first).put("720P").put(second))
            .put("header", JSONObject().put("X-Playback-Token", "direct-token").put("Referer", "$baseUrl/play-ref"))
            .put("danmaku", danmaku).put("quality", "1080P").toString()

        val play = ShortDramaRepository.play(sourceKey, "backend_v5", "episode|direct")

        assertEquals(listOf("backend_v5" to "episode|direct"), calls.toList())
        assertEquals(first, play.url)
        assertEquals(listOf("1080P", "720P"), play.qualities.map { it.name })
        assertEquals(listOf(first, second), play.qualities.map { it.url })
        assertEquals("1080P", play.quality)
        assertEquals(danmaku, play.danmaku)
        assertEquals("source-header", header(play, "X-Source"))
        assertEquals("direct-token", header(play, "X-Playback-Token"))
        assertEquals("ShortDramaFixture/1.0", header(play, "User-Agent"))
        assertEquals("$baseUrl/play-ref", header(play, "Referer"))
        assertTrue("Direct playback unexpectedly fetched or sniffed a page", requests.isEmpty())
    }

    @Test fun jsonParserAndWebViewResolveActualMediaAndPreservePlaybackMetadata() = runBlocking {
        val input = "$baseUrl/episode?token=a+b%2Fc"
        val danmaku = "$baseUrl/danmaku.xml"
        playerResponse = JSONObject().put("parse", 1).put("url", input)
            .put("playUrl", "json:$baseUrl/parse?url=")
            .put("click", "window.startPlayback();")
            .put("header", JSONObject().put("X-Playback-Token", "parsed-token").put("Referer", "$baseUrl/play-ref"))
            .put("danmaku", danmaku)
            .put("qualities", JSONArray().put(JSONObject().put("name", "Original").put("url", input)))
            .toString()

        val play = ShortDramaRepository.play(sourceKey, "backend_v5", "episode|parsed")

        assertEquals(listOf("backend_v5" to "episode|parsed"), calls.toList())
        val parserRequest = requests.single { it.path == "/parse" }
        assertEquals("url=$input", parserRequest.query)
        assertEquals("source-header", parserRequest.headers["x-source"])
        assertEquals("parsed-token", parserRequest.headers["x-playback-token"])
        assertEquals("$baseUrl/play-ref", parserRequest.headers["referer"])
        assertEquals("ShortDramaFixture/1.0", parserRequest.headers["user-agent"])
        assertTrue("The inherited click script did not execute in WebView", requests.any { it.path == "/page-script-ran" })
        assertEquals("$baseUrl/actual.mp4?ticket=resolved", play.url)
        assertTrue("Unresolved quality URLs must not survive parsing", play.qualities.isEmpty())
        assertEquals(danmaku, play.danmaku)
        assertEquals("source-header", header(play, "X-Source"))
        assertEquals("parsed-token", header(play, "X-Playback-Token"))
        assertEquals("ShortDramaFixture/1.0", header(play, "User-Agent"))
        assertEquals("mp4", header(play, "TVBox-Format"))
    }

    @Test fun sourceVideoCheckRejectsMp4DecoyAndAcceptsExtensionlessMedia() = runBlocking {
        customVideoCheck = true
        playerResponse = JSONObject().put("parse", 1).put("url", "$baseUrl/manual-watch").toString()

        val play = ShortDramaRepository.play(sourceKey, sourceKey, "episode|manual")

        assertEquals(listOf(sourceKey to "episode|manual"), calls.toList())
        assertTrue("Spider did not inspect the MP4 decoy", checkedVideos.contains("$baseUrl/decoy.mp4"))
        assertTrue("Spider did not inspect the extensionless candidate", checkedVideos.contains("$baseUrl/opaque-ticket"))
        assertEquals("$baseUrl/opaque-ticket", play.url)
    }

    private fun header(play: DramaPlay, name: String): String? =
        play.headers.entries.firstOrNull { it.key.equals(name, true) }?.value
}
