package com.github.tvbox.osc.mobile.ui.image

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.google.gson.JsonParser

/** 解析 TVBox 图片地址，规则同 core 的 ImgUtil.getUrl */
private fun parse(raw: String): Pair<String, NetworkHeaders?> {
    if (raw.startsWith("data:")) return raw to null
    val url = raw.substringBefore('@')
    if (url.isEmpty()) return "" to null

    val builder = NetworkHeaders.Builder()
    var hasHeader = false

    raw.substringAfter("@Headers=", "")
        .takeIf { it.isNotEmpty() }
        ?.substringBefore('@')
        ?.let { encoded ->
            runCatching { JsonParser.parseString(Uri.decode(encoded)).asJsonObject }
                .getOrNull()
                ?.entrySet()
                ?.forEach { (k, v) ->
                    builder.set(k, v.asString)
                    hasHeader = true
                }
        }

    fun valueOf(key: String): String? =
        raw.substringAfter("@$key=", "").takeIf { it.isNotEmpty() }?.substringBefore('@')

    valueOf("Cookie")?.let { builder.set("Cookie", it); hasHeader = true }
    valueOf("User-Agent")?.let { builder.set("User-Agent", it); hasHeader = true }
    valueOf("Referer")?.let { builder.set("Referer", it); hasHeader = true }

    return url to if (hasHeader) builder.build() else null
}

@Composable
fun rememberPicModel(raw: String?): ImageRequest? {
    val context = LocalContext.current
    return remember(raw, context) {
        if (raw.isNullOrBlank()) return@remember null
        val (url, headers) = parse(raw)
        if (url.isEmpty()) null
        else ImageRequest.Builder(context)
            .data(url)
            .apply { headers?.let { httpHeaders(it) } }
            .crossfade(180)
            .build()
    }
}
