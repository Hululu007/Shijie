package com.github.tvbox.osc.mobile.plugins.manager

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class PluginDownloaderTest {
    private lateinit var server: HttpServer
    private lateinit var directory: File
    private val executor = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
    private val base: String get() = "http://127.0.0.1:${server.address.port}"

    @Before fun setUp() {
        directory = Files.createTempDirectory("plugin-download-test").toFile()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = executor
        server.start()
    }

    @After fun tearDown() {
        server.stop(0)
        executor.shutdownNow()
        directory.deleteRecursively()
    }

    @Test fun followsRedirectAndReportsTheExactBytes() = runBlocking {
        val payload = "signed-plugin-placeholder".toByteArray()
        server.createContext("/redirect") {
            it.responseHeaders.add("Location", "/plugin?download=1")
            it.sendResponseHeaders(302, -1)
            it.close()
        }
        server.createContext("/plugin") {
            it.sendResponseHeaders(200, payload.size.toLong())
            it.responseBody.use { output -> output.write(payload) }
        }
        var last: PluginDownloadProgress? = null
        val file = PluginDownloader().download("$base/redirect", directory) { last = it }
        assertArrayEquals(payload, file.readBytes())
        assertEquals(payload.size.toLong(), last?.received)
        assertEquals(payload.size.toLong(), last?.total)
        assertEquals(1, directory.listFiles()!!.size)
    }

    @Test fun rejectsHtmlAndHttpErrorsWithoutLeavingFiles() = runBlocking {
        server.createContext("/html") {
            val bytes = "<html>download page</html>".toByteArray()
            it.responseHeaders.add("Content-Type", "text/html")
            it.sendResponseHeaders(200, bytes.size.toLong())
            it.responseBody.use { output -> output.write(bytes) }
        }
        server.createContext("/missing") { it.sendResponseHeaders(404, -1); it.close() }
        for (path in listOf("/html", "/missing")) {
            try {
                PluginDownloader().download(base + path, directory)
                fail("Expected a rejected download")
            } catch (_: IOException) {
                assertTrue(directory.listFiles()!!.isEmpty())
            }
        }
    }

    @Test fun limitsBothDeclaredAndChunkedPayloadSizes() = runBlocking {
        for ((path, length) in listOf("/declared" to 64L, "/chunked" to 0L)) {
            server.createContext(path) {
                it.sendResponseHeaders(200, length)
                try { it.responseBody.use { output -> output.write(ByteArray(64)) } } catch (_: IOException) { it.close() }
            }
            try {
                PluginDownloader(maxBytes = 16).download(base + path, directory)
                fail("Expected a size limit failure")
            } catch (error: IOException) {
                assertEquals("插件文件过大", error.message)
                assertTrue(directory.listFiles()!!.isEmpty())
            }
        }
    }

    @Test fun cancellationStopsAStreamingDownloadAndRemovesItsPartialFile() = runBlocking {
        val release = CountDownLatch(1)
        val progress = CompletableDeferred<Unit>()
        server.createContext("/slow") {
            it.sendResponseHeaders(200, 0)
            try {
                it.responseBody.use { output ->
                    output.write(ByteArray(8192))
                    output.flush()
                    release.await(10, TimeUnit.SECONDS)
                }
            } catch (_: IOException) { it.close() }
        }
        val download = async {
            PluginDownloader().download("$base/slow", directory) { if (it.received > 0) progress.complete(Unit) }
        }
        try {
            withTimeout(5000) { progress.await() }
            download.cancelAndJoin()
            assertTrue(download.isCancelled)
            assertTrue(directory.listFiles()!!.isEmpty())
        } finally { release.countDown() }
    }

    @Test fun rejectsNonHttpAddressesBeforeCreatingAnyFiles() = runBlocking {
        for (address in listOf("", "file:///tmp/a.koreplugin", "ftp://example.com/a", "not a link")) {
            try {
                PluginDownloader().download(address, directory)
                fail("Expected an invalid address")
            } catch (_: IllegalArgumentException) {
                assertTrue(directory.listFiles()!!.isEmpty())
            }
        }
    }
}
