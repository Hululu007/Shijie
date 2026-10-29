package com.github.tvbox.osc.mobile.data.shortdrama

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackUrlExpiryTest {
    private val now = 1_792_915_200_000L
    private val maximum = 120_000L

    @Test fun unixSecondsAndMillisecondsGiveTheSameSafeTtl() {
        assertEquals(60_000L, ttl("https://cdn.test/video?expire=${(now + 65_000) / 1_000}"))
        assertEquals(60_000L, ttl("https://cdn.test/video?Expires=${now + 65_000}"))
    }

    @Test fun expiredAndAlmostExpiredUrlsAreNotCached() {
        assertEquals(0L, ttl("https://cdn.test/video?exp=${(now - 1_000) / 1_000}"))
        assertEquals(0L, ttl("https://cdn.test/video?x-expires=${now + 4_999}"))
    }

    @Test fun earliestQualityExpiryLimitsTheWholePlayResponse() {
        assertEquals(15_000L, playUrlCacheTtlMs(listOf(
            "https://cdn.test/video?expires=${(now + 90_000) / 1_000}",
            "https://cdn.test/hd?expiry=${now + 20_000}",
        ), now, maximum))
    }

    @Test fun unknownRelativeAndLongExpiryValuesKeepTheBoundedDefault() {
        assertEquals(maximum, ttl("https://cdn.test/video?expire=invalid"))
        assertEquals(maximum, ttl("https://cdn.test/video?expires=60"))
        assertEquals(maximum, ttl("https://cdn.test/video?expire=${Long.MAX_VALUE}"))
        assertEquals(maximum, ttl("https://cdn.test/video?expire=${now + 3_600_000}"))
    }

    private fun ttl(url: String) = playUrlCacheTtlMs(listOf(url), now, maximum)
}
