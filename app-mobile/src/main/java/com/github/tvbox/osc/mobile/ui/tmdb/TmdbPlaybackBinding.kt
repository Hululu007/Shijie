package com.github.tvbox.osc.mobile.ui.tmdb

/** Metadata IDs can be shared by multiple source titles, but their playback state cannot. */
internal data class TmdbPlaybackBinding(
    val tmdbId: Int,
    val isMovie: Boolean,
    val sourceKey: String?,
    val vodId: String?,
) {
    val viewModelKey: String
        get() = "tmdb:${if (isMovie) "movie" else "tv"}:$tmdbId:${keyPart(sourceKey)}:${keyPart(vodId)}"

    companion object {
        fun from(tmdbId: Int, isMovie: Boolean, ref: TmdbVodRef?) =
            TmdbPlaybackBinding(tmdbId, isMovie, ref?.sourceKey, ref?.vodId)

        // Length prefixes keep source IDs containing separators distinct; null is not empty.
        private fun keyPart(value: String?) = value?.let { "${it.length}:$it" } ?: "-"
    }
}
