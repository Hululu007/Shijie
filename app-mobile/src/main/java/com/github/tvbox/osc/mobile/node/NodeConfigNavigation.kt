package com.github.tvbox.osc.mobile.node

import android.net.Uri
import android.util.Base64

/** Same baseset routing as PeekPro's mode_shell_pro._handleItemTap. */
object NodeConfigNavigation {
    fun itemUrl(sourceKey: String, picture: String, id: String): String? {
        if (!sourceKey.contains("baseset")) return null
        if (!picture.startsWith("http")) return id.takeIf { it.startsWith("http") }
        var target = picture
        if (target.contains("/qr") && target.contains("text=")) {
            runCatching { Uri.parse(target).getQueryParameter("text") }.getOrNull()
                ?.takeIf { it.startsWith("http") }?.let { target = it }
        }
        if (target.contains("/proxy/")) {
            runCatching {
                String(Base64.decode(target.substringAfterLast("/proxy/"), Base64.DEFAULT), Charsets.UTF_8)
            }.getOrNull()?.takeIf { it.startsWith("http") }?.let { target = it }
        }
        return target
    }
}
