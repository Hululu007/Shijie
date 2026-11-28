package com.github.tvbox.osc.mobile.ui.tmdb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class TmdbPlaybackBindingTest {
    @Test fun sameTmdbTitleKeepsDifferentSitesAndVodIdsSeparate() {
        val original = binding("site-a", "vod-1")
        val differentSite = binding("site-b", "vod-1")
        val differentVod = binding("site-a", "vod-2")

        assertNotEquals(original, differentSite)
        assertNotEquals(original, differentVod)
        assertEquals(3, setOf(original.viewModelKey, differentSite.viewModelKey, differentVod.viewModelKey).size)
    }

    @Test fun movieAndTvWithTheSameNumericIdUseDifferentViewModels() {
        val ref = TmdbVodRef("site-a", "vod-1", "Title", null)
        val movie = TmdbPlaybackBinding.from(42, true, ref)
        val tv = TmdbPlaybackBinding.from(42, false, ref)

        assertNotEquals(movie, tv)
        assertNotEquals(movie.viewModelKey, tv.viewModelKey)
    }

    @Test fun changingOnlyNameOrPosterPreservesThePlaybackBinding() {
        val originalRef = TmdbVodRef("site-a", "vod-1", "Original title", "old-poster")
        val updatedRef = originalRef.copy(vodName = "Updated title", pic = "new-poster")
        val original = TmdbPlaybackBinding.from(42, false, originalRef)
        val updated = TmdbPlaybackBinding.from(42, false, updatedRef)

        assertEquals(original, updated)
        assertEquals(original.viewModelKey, updated.viewModelKey)
    }

    private fun binding(sourceKey: String, vodId: String) =
        TmdbPlaybackBinding.from(42, false, TmdbVodRef(sourceKey, vodId, "Title", null))
}
