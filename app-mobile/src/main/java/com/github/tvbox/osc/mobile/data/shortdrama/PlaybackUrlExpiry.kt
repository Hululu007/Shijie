package com.github.tvbox.osc.mobile.data.shortdrama

import okhttp3.HttpUrl

private val expirationParameters = setOf("expire", "expires", "expiry", "exp", "x-expires")

/** Absolute Unix seconds/milliseconds only; unknown signing formats retain the short default TTL. */
internal fun playUrlCacheTtlMs(urls: Iterable<String>, nowMs: Long, maxTtlMs: Long): Long {
    var earliestExpiry: Long? = null
    for (raw in urls) {
        val url = HttpUrl.parse(raw) ?: continue
        for (name in url.queryParameterNames()) {
            if (name.lowercase() !in expirationParameters) continue
            val value = url.queryParameter(name)?.toLongOrNull() ?: continue
            val expiresAt = when {
                value >= 1_000_000_000_000L -> value
                value >= 1_000_000_000L -> value * 1_000L
                else -> continue
            }
            earliestExpiry = earliestExpiry?.let { minOf(it, expiresAt) } ?: expiresAt
        }
    }
    return earliestExpiry?.let { minOf(maxTtlMs, (it - nowMs - 5_000L).coerceAtLeast(0L)) } ?: maxTtlMs
}
