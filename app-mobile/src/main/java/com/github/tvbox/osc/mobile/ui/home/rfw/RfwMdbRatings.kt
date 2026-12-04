package com.github.tvbox.osc.mobile.ui.home.rfw

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.tmdb.MdbListRatings
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

private data class Mark(val name: String, val suffix: String, val tile: Int? = null, val abbreviation: String = name)

// The positions correspond to the six marks shared with the portrait detail page.
private val marks = mapOf(
    "imdb" to Mark("IMDb", "/10", 0), "trakt" to Mark("Trakt", "%", 1),
    "tmdb" to Mark("TMDB", "%", 2), "letterboxd" to Mark("Letterboxd", "/5", 3),
    "tomatoes" to Mark("烂番茄影评人", "%", 4), "popcorn" to Mark("烂番茄观众", "%", 5),
    "metacritic" to Mark("Metacritic", "/100", abbreviation = "MC"),
    "metacriticuser" to Mark("Metacritic 用户", "/10", abbreviation = "MCu"),
    "rogerebert" to Mark("Roger Ebert", "/4", abbreviation = "RE"),
    "myanimelist" to Mark("MyAnimeList", "/10", abbreviation = "MAL"),
)

private data class Rating(val mark: Mark, val text: String)

private fun JSONArray.toRatings() = List(length()) { i ->
    val item = getJSONObject(i)
    val source = item.getString("source")
    val mark = marks[source] ?: Mark(source, "")
    val suffix = if (item.optBoolean("normalized")) "%" else mark.suffix
    Rating(mark, JSONObject.numberToString(item.getDouble("value")) + suffix)
}

@Composable
internal fun PeekMdbRatings(tmdbId: Int, isMovie: Boolean, color: Color, modifier: Modifier = Modifier) {
    val apiKey = TmdbStore.mdbListKey
    if (tmdbId <= 0 || apiKey.isBlank() || LocalRfwStatic.current) {
        Spacer(modifier.size(0.dp))
        return
    }
    key(tmdbId, isMovie, apiKey) {
        var ratings by remember { mutableStateOf(emptyList<Rating>()) }
        val active = LocalRfwPageActive.current
        LaunchedEffect(active) {
            if (active) ratings = MdbListRatings.loadAll(tmdbId, isMovie, apiKey).toRatings()
        }
        if (ratings.isEmpty()) Spacer(modifier.size(0.dp)) else RatingsRow(ratings, color, modifier)
    }
}

private data class RatingSize(val font: Int, val icon: Int, val gap: Int, val stacked: Boolean = false) {
    val style = TextStyle(fontSize = font.sp, fontWeight = FontWeight.Medium)
}

private val sizes = listOf(
    RatingSize(13, 14, 8), RatingSize(12, 13, 5), RatingSize(11, 12, 4),
    RatingSize(12, 13, 5, stacked = true), RatingSize(11, 12, 3, stacked = true),
)

@Composable
private fun RatingsRow(ratings: List<Rating>, color: Color, modifier: Modifier) {
    val assets = LocalContext.current.assets
    val sprite = remember(assets) {
        assets.open("tmdb-portrait/rating-marks.png").use { BitmapFactory.decodeStream(it).asImageBitmap() }
    }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
        val available = constraints.maxWidth
        val fit = remember(ratings, available, density, measurer) {
            sizes.firstOrNull { size ->
                fun width(text: String) = measurer.measure(text, size.style, softWrap = false).size.width
                with(density) {
                    val groupsWidth = ratings.sumOf { (mark, text) ->
                        val markWidth = if (mark.tile == null) width(mark.abbreviation) else size.icon.dp.roundToPx()
                        val scoreWidth = width(text)
                        if (size.stacked) maxOf(markWidth, scoreWidth) else markWidth + 3.dp.roundToPx() + scoreWidth
                    }
                    groupsWidth + (ratings.size - 1) * size.gap.dp.roundToPx() <= available
                }
            }
        }
        val size = fit ?: sizes.last()
        val style = size.style.copy(color = color)
        Row(
            modifier = if (fit == null) Modifier.horizontalScroll(rememberScrollState()) else Modifier,
            horizontalArrangement = Arrangement.spacedBy(size.gap.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (rating in ratings) {
                val label = Modifier.clearAndSetSemantics { contentDescription = "${rating.mark.name} ${rating.text}" }
                val content: @Composable () -> Unit = {
                    RatingMark(rating.mark, size, style, sprite)
                    BasicText(rating.text, style = style, maxLines = 1, softWrap = false)
                }
                if (size.stacked) {
                    Column(label, horizontalAlignment = Alignment.CenterHorizontally, content = { content() })
                } else {
                    Row(label, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) { content() }
                }
            }
        }
    }
}

@Composable
private fun RatingMark(mark: Mark, sizing: RatingSize, style: TextStyle, sprite: ImageBitmap) {
    val tile = mark.tile
    if (tile == null) {
        BasicText(mark.abbreviation, style = style, maxLines = 1, softWrap = false)
    } else {
        Canvas(Modifier.size(sizing.icon.dp)) {
            drawImage(sprite, srcOffset = IntOffset(tile * sprite.height, 0), srcSize = IntSize(sprite.height, sprite.height),
                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
        }
    }
}
