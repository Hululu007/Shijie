package com.github.tvbox.osc.mobile.ui.home.rfw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class RfwTmdbArtTest {
    private val imageBase = "https://image.tmdb.org/t/p"

    @Test
    fun upgradesCachedBackdropAndPosterSizesWithoutChangingTheirPaths() {
        listOf("w780", "w500", "w185", "h632").forEach { size ->
            assertEquals(
                "$imageBase/original/folder/image%20one.jpg?token=keep-w780",
                rfwOriginalTmdbImage("$imageBase/$size/folder/image%20one.jpg?token=keep-w780", imageBase),
            )
        }
    }

    @Test
    fun respectsTheConfiguredProxyAndItsPathPrefix() {
        val proxy = "https://images.example.com/proxy/t/p"
        assertEquals("$proxy/original/poster.jpg", rfwOriginalTmdbImage("$proxy/w500/poster.jpg", "$proxy/"))
        assertEquals("$imageBase/w780/backdrop.jpg", rfwOriginalTmdbImage("$imageBase/w780/backdrop.jpg", proxy))
    }

    @Test
    fun preservesExternalUrlsOriginalsAndUnrecognizedSizePaths() {
        listOf(
            "",
            "https://source.example.com/w780/poster.jpg",
            "$imageBase.evil.example/w780/poster.jpg",
            "$imageBase/original/image.jpg",
            "$imageBase/wide/image.jpg",
            "$imageBase/image.jpg?size=w780",
            "$imageBase/w780.jpg",
        ).forEach { url ->
            assertEquals(url, rfwOriginalTmdbImage(url, imageBase))
        }
        assertEquals("/w780/image.jpg", rfwOriginalTmdbImage("/w780/image.jpg", ""))
    }

    @Test
    fun upgradesBothCachedImagesWhileKeepingTheLogoAndMetadata() {
        val art = RfwTmdbArt(
            backdrop = "$imageBase/w780/backdrop.jpg",
            poster = "$imageBase/w500/poster.jpg",
            logo = "$imageBase/w500/logo.png",
            overview = "简介",
            tmdbId = 42,
        )
        val upgraded = art.withOriginalImages(imageBase)
        assertEquals(
            art.copy(backdrop = "$imageBase/original/backdrop.jpg", poster = "$imageBase/original/poster.jpg"),
            upgraded,
        )
        assertSame("已升级的素材应当复用原对象", upgraded, upgraded.withOriginalImages(imageBase))
    }
}
