package com.github.tvbox.osc.mobile.plugins.manager

import com.github.tvbox.osc.mobile.plugins.PluginPackageInstaller
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal data class PluginDownloadProgress(val received: Long, val total: Long?)

/** Downloads to private temporary storage; the installer remains the trust boundary. */
internal class PluginDownloader(
    private val calls: Call.Factory = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
    private val maxBytes: Long = PluginPackageInstaller.MAX_PACKAGE_SIZE,
) {
    suspend fun download(
        address: String,
        directory: File,
        onProgress: (PluginDownloadProgress) -> Unit = {},
    ): File {
        val url = HttpUrl.parse(address.trim())
            ?: throw IllegalArgumentException("请输入有效的 HTTP 或 HTTPS 下载链接")
        check(directory.isDirectory || directory.mkdirs()) { "无法创建下载目录" }
        val temporary = File.createTempFile("plugin-", ".download", directory)
        val finished = CompletableDeferred<Unit>()
        try {
            return suspendCancellableCoroutine { continuation ->
                val call = calls.newCall(Request.Builder().url(url).build())
                continuation.invokeOnCancellation {
                    pluginCancelExecutor.execute { runCatching { call.cancel() } }
                }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, error: IOException) {
                        temporary.delete()
                        finished.complete(Unit)
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        try {
                            response.use {
                                if (!continuation.isActive) return
                                if (!it.isSuccessful) throw IOException("下载失败（HTTP ${it.code()}）")
                                val body = it.body() ?: throw IOException("下载内容为空")
                                if (body.contentType()?.subtype()?.contains("html", ignoreCase = true) == true) {
                                    throw IOException("链接返回的是网页，请填写插件文件的直接下载链接")
                                }
                                val total = body.contentLength().takeIf { size -> size >= 0 }
                                if (total != null && total > maxBytes) throw IOException("插件文件过大")
                                var received = 0L
                                var lastUpdate = 0L
                                onProgress(PluginDownloadProgress(0, total))
                                body.byteStream().use { input ->
                                    temporary.outputStream().use { output ->
                                        val buffer = ByteArray(65536)
                                        while (continuation.isActive) {
                                            val count = input.read(buffer)
                                            if (count < 0) break
                                            received += count
                                            if (received > maxBytes) throw IOException("插件文件过大")
                                            output.write(buffer, 0, count)
                                            val now = System.nanoTime()
                                            if (now - lastUpdate >= 100_000_000L) {
                                                onProgress(PluginDownloadProgress(received, total))
                                                lastUpdate = now
                                            }
                                        }
                                    }
                                }
                                if (!continuation.isActive) return
                                if (received == 0L) throw IOException("下载内容为空")
                                if (total != null && received != total) throw IOException("下载不完整，请重试")
                                onProgress(PluginDownloadProgress(received, total))
                                continuation.resume(temporary)
                            }
                        } catch (error: Exception) {
                            if (continuation.isActive) continuation.resumeWithException(error)
                        } finally {
                            // Also closes/deletes a response delivered after cancellation.
                            if (!continuation.isCompleted || continuation.isCancelled) temporary.delete()
                            finished.complete(Unit)
                        }
                    }
                })
            }
        } catch (error: Throwable) {
            // Wait briefly for the socket callback to close its file before deleting it,
            // without hanging indefinitely if DNS/connect is stalled; callback finally also deletes it.
            if (error is CancellationException) withContext(NonCancellable) { withTimeoutOrNull(1_500L) { finished.await() } }
            temporary.delete()
            throw error
        }
    }
}

private val pluginCancelExecutor = Executors.newCachedThreadPool { task ->
    Thread(task, "plugin-cancel").apply { isDaemon = true }
}
