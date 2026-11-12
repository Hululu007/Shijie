package com.github.tvbox.osc.mobile.data.push

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.github.tvbox.osc.base.App
import com.github.tvbox.osc.util.DefaultConfig
import com.google.gson.JsonParser
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlin.coroutines.resume

/** 每次解析拥有独立的临时 WebView；成功、失败、超时或切集取消时均在主线程销毁。 */
object MobileWebSniffer {
    data class Result(val url: String, val headers: Map<String, String>)

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun resolve(url: String, headers: Map<String, String>, timeoutMs: Long = 20_000): Result {
        val initialUrl = MobileWebSniffRules.httpUrl(url)
            ?: throw IOException("网页解析只支持 HTTP 或 HTTPS 地址")
        require(timeoutMs > 0) { "网页解析超时必须大于 0" }
        val initialHeaders = MobileWebSniffRules.safeHeaders(headers)
        val startedAt = System.nanoTime()
        // 无后缀媒体也可能无法被 WebView 播放。只检查响应头，不下载视频内容；
        // 探测与网页解析共用总超时，探测失败最多占用 2.5 秒。
        withTimeoutOrNull(minOf(timeoutMs, 2_500L)) { probeMedia(initialUrl, initialHeaders) }
            ?.let { return it }
        val remainingMs = timeoutMs - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
        if (remainingMs <= 0) throw IOException("视频地址解析超时，请检查地址或网络")
        return withContext(Dispatchers.Main.immediate) {
            coroutineScope {
                val found = CompletableDeferred<Result>()
                val active = AtomicBoolean(true)
                val handler = Handler(Looper.getMainLooper())
                var webView: WebView? = null
                var pollJob: Job? = null
                var pageUrl = initialUrl
                var userAgent = ""

                fun fail(message: String) {
                    if (active.get()) found.completeExceptionally(IOException(message))
                }

                fun offer(candidate: String, requestHeaders: Map<String, String>, mediaElement: Boolean = false, referer: String? = null) {
                    if (!active.get() || !MobileWebSniffRules.allowsMediaCandidate(candidate)) return
                    if (!mediaElement && !MobileWebSniffRules.hasMediaExtension(candidate) &&
                        !runCatching { DefaultConfig.isVideoFormat(candidate) }.getOrDefault(false)) return
                    // shouldInterceptRequest 在工作线程调用，CookieManager 和 WebView 状态留在主线程读取。
                    handler.post {
                        if (!active.get() || found.isCompleted) return@post
                        val cookie = runCatching { CookieManager.getInstance().getCookie(candidate) }.getOrNull()
                        found.complete(Result(candidate, MobileWebSniffRules.playbackHeaders(
                            initialUrl, candidate, referer ?: pageUrl, initialHeaders, requestHeaders, userAgent, cookie,
                        )))
                    }
                }

                try {
                    val view = WebView(App.getInstance().applicationContext)
                    webView = view
                    view.settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        @Suppress("DEPRECATION")
                        allowFileAccessFromFileURLs = false
                        @Suppress("DEPRECATION")
                        allowUniversalAccessFromFileURLs = false
                        javaScriptCanOpenWindowsAutomatically = false
                        setSupportMultipleWindows(false)
                        mediaPlaybackRequiresUserGesture = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        initialHeaders.entries.firstOrNull { it.key.equals("User-Agent", true) }
                            ?.value?.takeIf { it.isNotBlank() }?.let { userAgentString = it }
                        userAgent = userAgentString
                    }
                    // 不添加 JavascriptInterface，也不向网页授予应用权限。
                    view.webChromeClient = WebChromeClient()
                    view.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                            MobileWebSniffRules.httpUrl(request.url.toString()) == null

                        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                            if (!active.get()) return
                            url?.let(MobileWebSniffRules::httpUrl)?.let { pageUrl = it }
                        }

                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                            if (!active.get()) return emptyResponse()
                            val requestUrl = request.url.toString()
                            val scheme = request.url.scheme.orEmpty()
                            if (scheme.equals("file", true) || scheme.equals("content", true)) return emptyResponse()
                            // 入口可能是带 m3u8 参数的 HTML 页面。主文档不能仅凭 URL
                            // 命中视频规则就返回；直链由响应类型探测识别，网页继续查找媒体请求。
                            if (!request.isForMainFrame && request.method.equals("GET", true)) {
                                offer(requestUrl, request.requestHeaders.orEmpty().toMap())
                            }
                            return null
                        }

                        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                            if (request.isForMainFrame) fail("网页加载失败，请检查地址和网络")
                        }

                        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                            if (request.isForMainFrame && errorResponse.statusCode >= 400) {
                                fail("网页加载失败：HTTP ${errorResponse.statusCode}")
                            }
                        }

                        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                            handler.cancel()
                            if (error.url == pageUrl) fail("网页证书验证失败，无法解析")
                        }

                        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                            fail("网页解析进程已退出，请重试")
                            return true
                        }
                    }
                    // 不附着 Activity，避免页面跳转或旋转后泄漏 Activity；给响应式播放器一个有效视口。
                    view.layout(0, 0, 1280, 720)
                    view.loadUrl(initialUrl, initialHeaders)
                    pollJob = launch {
                        while (isActive && active.get() && !found.isCompleted) {
                            view.evaluateJavascript(MEDIA_SCRIPT) { value ->
                                if (!active.get() || found.isCompleted) return@evaluateJavascript
                                runCatching {
                                    val encoded = JsonParser.parseString(value)
                                    if (!encoded.isJsonPrimitive) return@runCatching
                                    JsonParser.parseString(encoded.asString).asJsonArray.forEach { element ->
                                        val media = element.asJsonObject
                                        offer(media.get("url").asString, emptyMap(), true, media.get("page").asString)
                                    }
                                }
                            }
                            delay(350)
                        }
                    }
                    withTimeoutOrNull(remainingMs) { found.await() }
                        ?: throw IOException("未找到可播放的视频，网页可能需要登录、验证或专用推送源")
                } finally {
                    active.set(false)
                    pollJob?.cancel()
                    found.cancel()
                    handler.removeCallbacksAndMessages(null)
                    webView?.let { view ->
                        runCatching { view.stopLoading() }
                        runCatching { view.webViewClient = WebViewClient() }
                        runCatching { view.webChromeClient = null }
                        runCatching { view.removeAllViews() }
                        runCatching { view.destroy() }
                    }
                }
            }
        }
    }

    // 使用标准证书校验，不继承其它请求客户端可能存在的宽松 SSL 或整包日志拦截器。
    private val probeClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(1_500, TimeUnit.MILLISECONDS)
            .readTimeout(1_500, TimeUnit.MILLISECONDS)
            .callTimeout(2_500, TimeUnit.MILLISECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .build()
    }

    private suspend fun probeMedia(url: String, headers: Map<String, String>): Result? {
        val call = runCatching {
            val request = Request.Builder().url(url)
            headers.forEach { (name, value) -> request.header(name, value) }
            request.header("Range", "bytes=0-0").header("Accept-Encoding", "identity")
            probeClient.newCall(request.build())
        }.getOrNull() ?: return null
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, error: IOException) {
                    if (continuation.isActive) continuation.resume(null)
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        if (response.isSuccessful && MobileWebSniffRules.isMediaContentType(response.header("Content-Type"))) {
                            Result(response.request().url().toString(), headers)
                        } else null
                    } catch (_: Exception) {
                        null
                    } finally {
                        // 即使服务端忽略 Range 返回整部视频，也先取消连接再关闭响应，避免读取或排空大文件。
                        call.cancel()
                        runCatching { response.close() }
                    }
                    if (continuation.isActive) continuation.resume(result)
                }
            })
        }
    }

    private fun emptyResponse() = WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))

    private val MEDIA_SCRIPT = """
        (function() {
          var result = [], visited = 0;
          function visit(win) {
            if (++visited > 16) return;
            try {
              var doc = win.document;
              var nodes = doc.querySelectorAll('video,audio');
              for (var i = 0; i < nodes.length; i++) {
                var media = nodes[i];
                var src = media.currentSrc || media.src || '';
                if (/^https?:\/\//i.test(src)) result.push({url: src, page: doc.location.href});
                if (media.paused) {
                  media.muted = true;
                  var playing = media.play();
                  if (playing && playing.catch) playing.catch(function() {});
                }
              }
              for (var n = 0; n < win.frames.length; n++) visit(win.frames[n]);
            } catch (e) {}
          }
          visit(window);
          return JSON.stringify(result.slice(0, 24));
        })();
    """.trimIndent()
}
