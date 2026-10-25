package com.github.tvbox.osc.mobile.ui.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.TimeUnit

/**
 * WS 实时弹幕服务（PeekPro T4WsDanmakuService 一比一移植）：
 * 弹幕地址是 ws:// 或 wss://（允许 danmaku: 前缀）时，不走"拉取+解析"，
 * 而是连上 WebSocket 持续收弹幕，每条解码后立即推入弹幕层（addLiveDanmaku）。
 * 同地址已连接不重连；换集/换线路/释放播放器时 close。
 */
class WsDanmakuService(
    private val context: Context,
    private val onDanmaku: (content: String, mode: Int, color: Int, fontSize: Float) -> Unit,
    private val isActive: () -> Boolean = { true },
) {
    /** 一条解码后的实时弹幕（PeekPro _buildDanmakuItem 四字段） */
    private data class LiveItem(val content: String, val mode: Int, val color: Int, val fontSize: Float)

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // WS 长连接不读超时
        .build()

    private val mainHandler = Handler(Looper.getMainLooper())

    private var webSocket: WebSocket? = null
    private var currentUrl: String? = null
    private var closedManually = false

    val isConnected: Boolean get() = webSocket != null

    companion object {
        /** PeekPro normalizeWsDanmakuUrl：剥掉 danmaku: 前缀 */
        fun normalizeWsDanmakuUrl(url: String?): String? {
            if (url == null) return null
            val trimmed = url.trim()
            if (trimmed.isEmpty()) return null
            return if (trimmed.startsWith("danmaku:")) {
                trimmed.substring("danmaku:".length).trim()
            } else {
                trimmed
            }
        }
    }

    /**
     * 连接（PeekPro connect 语义）：同地址已连接直接复用；换地址先关旧连接。
     * PeekPro 默认 heartbeatMessage=null 不发心跳，这里同样默认不发。
     */
    fun connect(
        rawUrl: String,
        heartbeatMessage: String? = null,
        showToast: Boolean = true,
    ) {
        val wsUrl = normalizeWsDanmakuUrl(rawUrl)
        if (wsUrl.isNullOrEmpty()) {
            if (showToast) toast("无效的 WS 弹幕地址")
            return
        }
        if (currentUrl == wsUrl && webSocket != null) return

        close()
        closedManually = false
        currentUrl = wsUrl

        val request = Request.Builder().url(wsUrl).build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!isActive()) {
                    webSocket.close(1000, null)
                    return
                }
                if (heartbeatMessage != null) {
                    runCatching { webSocket.send(heartbeatMessage) }
                }
                if (showToast) toast("WS弹幕已连接")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (!isActive()) return
                for (item in collectDanmakuItems(text)) {
                    if (!isActive()) return
                    mainHandler.post { onDanmaku(item.content, item.mode, item.color, item.fontSize) }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                this@WsDanmakuService.webSocket = null
                if (!closedManually) toast("WS弹幕连接异常: ${t.message ?: t.javaClass.simpleName}")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                this@WsDanmakuService.webSocket = null
                if (!closedManually) toast("WS弹幕连接已关闭")
            }
        })
    }

    fun close() {
        closedManually = true
        runCatching { webSocket?.close(1000, null) }
        webSocket = null
        currentUrl = null
    }

    private fun toast(text: String) {
        mainHandler.post {
            if (isActive()) Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }

    // ---- 解码（PeekPro _decodeDanmakuItems/_collectDanmakuItems 递归遍历同款） ----

    private fun collectDanmakuItems(raw: String): List<LiveItem> {
        val parsed = normalizeMessage(raw) ?: return emptyList()
        val results = ArrayList<LiveItem>()
        collect(parsed, results, directTextExtracted = false)
        return results
    }

    private fun normalizeMessage(raw: String): Any? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return try {
            JSONTokener(trimmed).nextValue()
        } catch (_: Throwable) {
            trimmed
        }
    }

    private fun collect(source: Any?, output: MutableList<LiveItem>, directTextExtracted: Boolean) {
        when (source) {
            null -> return
            is JSONArray -> for (i in 0 until source.length()) collect(source.opt(i), output, false)
            is String -> {
                val text = source.trim()
                if (text.isNotEmpty()) output.add(LiveItem(text, 1, 16777215, 25f))
            }
            is JSONObject -> {
                val direct = buildFromMap(source)
                if (direct != null) output.add(direct)
                val childKeys = arrayOf(
                    "data", "list", "items", "danmakus", "danmaku_list",
                    "messages", "message", "payload", "body", "msg", "content",
                )
                val directTextKeys = setOf("message", "body", "msg", "content")
                for (key in childKeys) {
                    if (!source.has(key)) continue
                    val child = source.opt(key)
                    // 当前 map 已用该字符串字段当弹幕正文时不再重复递归同一字段（PeekPro 同注释语义）
                    if (direct != null && key in directTextKeys && child is String) continue
                    collect(child, output, direct != null)
                }
            }
        }
    }

    private fun buildFromMap(map: JSONObject): LiveItem? {
        val content = extractText(map) ?: return null
        if (content.isBlank()) return null
        val mode = readInt(map, arrayOf("mode", "type", "position")) ?: 1
        val color = readColor(map, arrayOf("color", "colour", "textColor")) ?: 16777215
        val fontSize = readDouble(map, arrayOf("fontSize", "fontsize", "size")) ?: 25.0
        return LiveItem(content, normalizeMode(mode), color, fontSize.toFloat())
    }

    private fun extractText(map: JSONObject): String? {
        val textKeys = arrayOf(
            "content", "text", "msg", "message", "danmaku", "body", "textContent", "name",
        )
        for (key in textKeys) {
            val value = map.opt(key)
            if (value is String && value.isNotBlank()) return value.trim()
        }
        return null
    }

    private fun readInt(map: JSONObject, keys: Array<String>): Int? {
        for (key in keys) {
            when (val value = map.opt(key)) {
                is Int -> return value
                is Number -> return value.toInt()
                is String -> value.toIntOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun readDouble(map: JSONObject, keys: Array<String>): Double? {
        for (key in keys) {
            when (val value = map.opt(key)) {
                is Double -> return value
                is Number -> return value.toDouble()
                is String -> value.toDoubleOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun readColor(map: JSONObject, keys: Array<String>): Int? {
        for (key in keys) {
            when (val value = map.opt(key)) {
                is Int -> return value
                is Number -> return value.toInt()
                is String -> {
                    val trimmed = value.trim()
                    if (trimmed.isEmpty()) continue
                    if (trimmed.startsWith("#")) {
                        runCatching { return trimmed.substring(1).toInt(16) }
                    }
                    if (trimmed.startsWith("0x") || trimmed.startsWith("0X")) {
                        runCatching { return trimmed.substring(2).toInt(16) }
                    }
                    trimmed.toIntOrNull()?.let { return it }
                }
            }
        }
        return null
    }

    /** PeekPro _normalizeMode：只认 4 底部/5 顶部/7 特殊，其余归 1 滚动 */
    private fun normalizeMode(mode: Int): Int =
        if (mode == 4 || mode == 5 || mode == 7) mode else 1
}
