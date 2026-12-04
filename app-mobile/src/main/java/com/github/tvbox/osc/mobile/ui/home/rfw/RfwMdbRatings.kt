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
        var ratings by remember { mutableStateOf(JSONArray()) }
        val active = LocalRfwPageActive.current
        LaunchedEffect(active) {
            if (active) ratings = MdbListRatings.loadAll(tmdbId, isMovie, apiKey)
        }
        if (ratings.length() == 0) Spacer(modifier.size(0.dp)) else MdbRatingsRow(ratings, color, modifier, BiasAlignment(alignment.x, alignment.y))
    }
}
