package com.github.tvbox.osc.mobile.data.push

import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 真实 WebView 回归：网页参数里的 m3u8 不能截断嗅探流程。 */
class MobileWebSnifferTest {
    private lateinit var server: NanoHTTPD
    private lateinit var baseUrl: String

    @Before fun setUp() {
        server = object : NanoHTTPD("127.0.0.1", 0) {
            override fun serve(session: IHTTPSession): Response = when (session.uri) {
                "/watch.php" -> newFixedLengthResponse(
                    Response.Status.OK,
                    "text/html; charset=utf-8",
                    """<!doctype html><html><body><script>
                        setTimeout(function() { fetch('/actual.mp4'); }, 100);
                    </script></body></html>""".trimIndent(),
                )
                "/stream" -> newFixedLengthResponse(
                    Response.Status.OK, "application/vnd.apple.mpegurl", "#EXTM3U\n#EXT-X-ENDLIST\n",
                )
                else -> newFixedLengthResponse(Response.Status.OK, "video/mp4", "")
            }
        }.apply { start(NanoHTTPD.SOCKET_READ_TIMEOUT, false) }
        baseUrl = "http://127.0.0.1:${server.listeningPort}"
    }

    @After fun tearDown() {
        server.stop()
    }

    @Test fun webpageWithM3u8QueryResolvesItsActualMediaRequest() = runBlocking {
        val page = "$baseUrl/watch.php?m3u8=unrelated.m3u8"
        val result = MobileWebSniffer.resolve(page, emptyMap(), 10_000)
        assertEquals("$baseUrl/actual.mp4", result.url)
        assertTrue(result.headers.entries.any { it.key.equals("User-Agent", true) && it.value.isNotBlank() })
        assertTrue(result.headers.entries.any { it.key.equals("Referer", true) && it.value.startsWith(baseUrl) })
    }

    @Test fun mediaWithoutExtensionIsRecognizedFromResponseType() = runBlocking {
        val url = "$baseUrl/stream"
        val result = MobileWebSniffer.resolve(url, mapOf("X-Playback-Token" to "test"), 10_000)
        assertEquals(url, result.url)
        assertEquals("test", result.headers["X-Playback-Token"])
    }
}
