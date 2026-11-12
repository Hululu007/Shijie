package com.github.tvbox.osc.mobile.data.push

import java.net.URI
import java.util.Locale

/** 与 WebView 无关的地址和请求头筛选，避免把网页、分片或嵌套在参数里的视频地址误当成媒体。 */
internal object MobileWebSniffRules {
    private val mediaExtensions = setOf("m3u8", "mpd", "mp4", "m4v", "webm", "flv", "avi", "mkv", "mov", "rm", "rmvb", "wmv", "mpg", "mpeg", "mp3", "m4a", "aac", "ogg", "wav", "flac")
    private val excludedExtensions = setOf("html", "htm", "js", "css", "json", "xml", "jpg", "jpeg", "png", "gif", "webp", "svg", "ico", "woff", "woff2", "ttf", "ts", "m4s", "vtt", "srt", "ass")
    private val blockedHeaders = setOf("host", "connection", "content-length", "transfer-encoding", "accept-encoding", "range", "if-range", "if-none-match", "if-modified-since", "proxy-authorization", "proxy-connection", "keep-alive", "te", "trailer", "upgrade")
    private val headerName = Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")
    private val mediaMime = Regex("(?:video|audio)/[a-z0-9.+-]+")

    fun isMediaContentType(contentType: String?): Boolean {
        val mime = contentType.orEmpty().substringBefore(';').trim().lowercase(Locale.ROOT)
        return mediaMime.matches(mime) || mime in setOf(
            "application/vnd.apple.mpegurl", "application/x-mpegurl", "application/mpegurl", "application/dash+xml",
        )
    }

    fun httpUrl(value: String): String? {
        val text = value.trim()
        if (text.isEmpty() || text.any { it.code < 32 || it.code == 127 }) return null
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (!uri.scheme.equals("http", true) && !uri.scheme.equals("https", true)) return null
        if (uri.host.isNullOrBlank() || uri.rawUserInfo != null) return null
        return text
    }

    fun allowsMediaCandidate(value: String): Boolean {
        val url = httpUrl(value) ?: return false
        val uri = URI(url)
        val path = uri.path.orEmpty().lowercase(Locale.ROOT)
        if (path.substringAfterLast('/').substringAfterLast('.', "") in excludedExtensions) return false
        // 解析页面中 url=https://...mp4 的参数不能作为播放器直链。
        if (uri.rawQuery.orEmpty().contains(Regex("(?:^|&)(?:url|v|target|redirect|redirect_uri|src)=https?(?::|%3a)", RegexOption.IGNORE_CASE))) return false
        return true
    }

    fun hasMediaExtension(value: String): Boolean {
        if (!allowsMediaCandidate(value)) return false
        val path = URI(value.trim()).path.orEmpty().lowercase(Locale.ROOT)
        return path.substringAfterLast('/').substringAfterLast('.', "") in mediaExtensions
    }

    fun sameOrigin(first: String, second: String): Boolean {
        val a = httpUrl(first)?.let(::URI) ?: return false
        val b = httpUrl(second)?.let(::URI) ?: return false
        fun port(uri: URI) = if (uri.port >= 0) uri.port else if (uri.scheme.equals("https", true)) 443 else 80
        return a.scheme.equals(b.scheme, true) && a.host.equals(b.host, true) && port(a) == port(b)
    }

    fun safeHeaders(headers: Map<String, String>): Map<String, String> = buildMap {
        headers.forEach { (rawName, value) ->
            val name = rawName.trim()
            if (!headerName.matches(name) || value.any { it == '\r' || it == '\n' || it.code == 0 }) return@forEach
            if (name.lowercase(Locale.ROOT) in blockedHeaders || name.startsWith("sec-", true)) return@forEach
            keys.firstOrNull { it.equals(name, true) }?.let(::remove)
            put(name, value)
        }
    }

    fun playbackHeaders(
        initialUrl: String,
        mediaUrl: String,
        pageUrl: String,
        initialHeaders: Map<String, String>,
        requestHeaders: Map<String, String>,
        userAgent: String,
        cookie: String?,
    ): Map<String, String> {
        val output = linkedMapOf<String, String>()
        fun put(name: String, value: String) {
            output.keys.firstOrNull { it.equals(name, true) }?.let(output::remove)
            output[name] = value
        }
        val sameOrigin = sameOrigin(initialUrl, mediaUrl)
        safeHeaders(initialHeaders).forEach { (name, value) ->
            // 页面登录凭据和自定义令牌只传给原站；跨站媒体以浏览器实际发送的请求头为准。
            if (sameOrigin || name.equals("User-Agent", true) || name.equals("Referer", true) || name.equals("Origin", true)) put(name, value)
        }
        safeHeaders(requestHeaders).forEach { (name, value) -> put(name, value) }
        if (output.keys.none { it.equals("User-Agent", true) } && userAgent.isNotBlank()) put("User-Agent", userAgent)
        if (output.keys.none { it.equals("Referer", true) }) httpUrl(pageUrl)?.let { put("Referer", it) }
        if (!cookie.isNullOrBlank()) safeHeaders(mapOf("Cookie" to cookie))["Cookie"]?.let { put("Cookie", it) }
        return output
    }
}
