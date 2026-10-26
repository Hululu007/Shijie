package com.github.tvbox.osc.mobile.node

import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.HistoryHelper
import com.orhanobut.hawk.Hawk
import java.io.File
import java.net.URI
import java.security.MessageDigest

/** 一条 node 接口（与普通接口同存于 HawkConfig.API_LINE_LIST，靠 URL 分流） */
data class NodeJsApi(val name: String, val url: String) {
    val isLocal: Boolean get() = !url.startsWith("http", ignoreCase = true)
}

/**
 * node 接口的判定与缓存键。接口列表本身由「接口配置」页维护，
 * 这里只做 URL 识别、目录归一化和当前项读取。
 */
object NodeJsApiStore {
    private const val CACHE_ROOT = "nodejs_cache"

    private fun cachePolicyKey(url: String) = "nodejs_cache_duration_${md5(normalizeUrlForCache(url))}"

    // PeekPro default: validate remote MD5 on every launch. Reuse without
    // network access only for the duration explicitly chosen for this entry.
    fun cacheDurationMinutes(url: String): Int = Hawk.get(cachePolicyKey(url), 0).coerceAtLeast(0)

    fun setCacheDurationMinutes(url: String, minutes: Int) {
        if (minutes <= 0) Hawk.delete(cachePolicyKey(url)) else Hawk.put(cachePolicyKey(url), minutes)
    }

    fun isNodeUrl(url: String?): Boolean {
        val clean = url?.trim().orEmpty()
        if (clean.isEmpty() || clean.startsWith("assets://")) return false
        val lower = clean.substringBefore('?').substringBefore('#').lowercase()
        return lower.endsWith("index.js.md5")
    }

    fun activeUrl(): String {
        val current = Hawk.get(HawkConfig.API_URL, "").orEmpty().trim()
        return if (isNodeUrl(current)) current else ""
    }

    /** 只同步内存镜像，不改 HawkConfig.API_URL（由接口配置页写入） */
    fun setActive(url: String) {
        if (NodeSpiderRegistry.activeConfigUrl.value == url) return
        NodeSpiderRegistry.activeConfigUrl.value = url
        NodeSpiderRegistry.clearSpiders()
    }

    fun clearActive() {
        NodeSpiderRegistry.activeConfigUrl.value = ""
        NodeSpiderRegistry.clearSpiders()
    }

    fun list(): List<NodeJsApi> {
        val lines: List<String> = Hawk.get(HawkConfig.API_LINE_LIST, ArrayList<String>())
        return lines.mapNotNull { line ->
            val url = HistoryHelper.getApiLineUrl(line)
            if (!isNodeUrl(url)) return@mapNotNull null
            val name = HistoryHelper.getApiLineName(line).ifBlank { url }
            NodeJsApi(name, url)
        }
    }

    fun nameOf(url: String): String =
        list().firstOrNull { it.url == url }?.name ?: url

    /** Peek keeps the saved source if present, otherwise uses list order.
     * indexs=1 and baseset are valid home sources, not reasons to skip a source.
     */
    fun preferredSource(): com.github.tvbox.osc.bean.SourceBean? {
        val nodes = com.github.tvbox.osc.api.ApiConfig.get().getSwitchSourceBeanList()
            .filter { com.github.tvbox.osc.api.ApiConfig.isNodeJsSource(it) }
        val saved = Hawk.get(HawkConfig.HOME_API, "").orEmpty().removePrefix("nodejs_")
        return nodes.firstOrNull { saved.isNotEmpty() && it.key.removePrefix("nodejs_") == saved }
            ?: nodes.firstOrNull()
    }

    fun isLocal(url: String): Boolean = !url.startsWith("http", ignoreCase = true)

    fun localIndexFile(url: String): File? {
        val raw = url.trim().removePrefix("file://")
        val file = File(raw)
        return if (file.exists()) file else file.parentFile?.let { File(it, "index.js") }?.takeIf { f -> f.exists() }
    }

    fun cacheDirFor(context: android.content.Context, url: String): File =
        File(File(context.filesDir, CACHE_ROOT), md5(normalizeUrlForCache(url))).apply { mkdirs() }

    fun profileDir(context: android.content.Context): File =
        File(context.filesDir, "nodejs_profile").apply { mkdirs() }

    /**
     * md5 只按 URL 的协议/主机/端口/路径/查询/片段算，去掉 user:pass，
     * 否则同一接口带不带 Basic Auth 会落到两个缓存目录。
     */
    fun normalizeUrlForCache(url: String): String {
        val raw = url.trim()
        if (!raw.startsWith("http", ignoreCase = true)) return raw.removePrefix("file://")
        return try {
            val uri = URI(raw)
            val host = uri.host ?: return raw
            val scheme = (uri.scheme ?: "http").lowercase()
            val port = if (uri.port > 0) ":${uri.port}" else ""
            val path = uri.rawPath.orEmpty()
            val query = uri.rawQuery?.let { "?$it" }.orEmpty()
            val fragment = uri.rawFragment?.let { "#$it" }.orEmpty()
            "$scheme://${host.lowercase()}$port$path$query$fragment"
        } catch (_: Exception) {
            raw
        }
    }

    fun basicAuthHeader(url: String): String? {
        val match = Regex("^(https?)://([^/@]+)@").find(url) ?: return null
        val credentials = java.net.URLDecoder.decode(match.groupValues[2], "UTF-8")
        val encoded = android.util.Base64.encodeToString(
            credentials.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP,
        )
        return "Basic $encoded"
    }

    fun stripBasicAuth(url: String): String =
        url.replace(Regex("^(https?)://([^/@]+)@"), "$1://")

    fun md5(text: String): String {
        val bytes = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
