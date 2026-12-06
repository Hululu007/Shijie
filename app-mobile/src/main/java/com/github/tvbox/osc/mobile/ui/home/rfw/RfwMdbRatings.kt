package com.github.tvbox.osc.mobile.ui.home.rfw

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.tmdb.MdbListRatings
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.tmdb.MdbRatingsRow
import org.json.JSONArray

@Composable
internal fun PeekMdbRatings(
    tmdbId: Int, isMovie: Boolean, color: Color, modifier: Modifier = Modifier, alignment: RAlign = RAlign.Center,
) {
    val apiKey = TmdbStore.mdbListKey
    if (tmdbId <= 0 || apiKey.isBlank() || LocalRfwStatic.current) {
        Spacer(modifier.size(0.dp))
        return
    }
    key(tmdbId, isMovie, apiKey) {
        var ratings by remember { mutableStateOf(MdbListRatings.cachedAll(tmdbId, isMovie, apiKey) ?: JSONArray()) }
        val active = LocalRfwPageActive.current
        // Pager composes adjacent pages ahead of time; read their cache before they become current.
        LaunchedEffect(active) {
            val loaded = MdbListRatings.loadAll(tmdbId, isMovie, apiKey)
            if (loaded.length() > 0) ratings = loaded
        }
        if (ratings.length() == 0) Spacer(modifier.size(0.dp)) else MdbRatingsRow(
            ratings, color, modifier, BiasAlignment(alignment.x, alignment.y), showDenominators = false,
        )
    }
}
