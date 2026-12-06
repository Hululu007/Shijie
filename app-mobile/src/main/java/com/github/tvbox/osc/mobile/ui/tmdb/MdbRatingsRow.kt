package com.github.tvbox.osc.mobile.ui.tmdb

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import android.icu.text.CompactDecimalFormat
import java.util.Locale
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

private data class Rating(val mark: Mark, val text: String, val votes: Long?)

private fun JSONArray.toRatings(detail: Boolean, showDenominators: Boolean) = List(length()) { i ->
    val item = getJSONObject(i)
    val source = item.getString("source")
    val mark = marks[source] ?: Mark(source, "")
    val scale = if (item.optBoolean("normalized")) "%" else if (detail && source == "tmdb") "/100" else mark.suffix
    val suffix = scale.takeUnless { !showDenominators && it.startsWith("/") }.orEmpty()
    Rating(mark, JSONObject.numberToString(item.getDouble("value")) + suffix, item.optLong("votes", -1).takeIf { detail && it >= 0 })
}

private data class RatingSize(val font: Int, val icon: Int, val gap: Int, val stacked: Boolean = false) {
    val style = TextStyle(fontSize = font.sp, fontWeight = FontWeight.Medium)
}

private val sizes = listOf(
    RatingSize(13, 14, 8), RatingSize(12, 13, 5), RatingSize(11, 12, 4),
    RatingSize(12, 13, 5, stacked = true), RatingSize(11, 12, 3, stacked = true),
)

@Composable
internal fun MdbRatingsRow(
    items: JSONArray, color: Color, modifier: Modifier, alignment: Alignment, showVotes: Boolean = false,
    showDenominators: Boolean = true,
) {
    val ratings = remember(items, showVotes, showDenominators) { items.toRatings(showVotes, showDenominators) }
    val formatter = remember { CompactDecimalFormat.getInstance(Locale.US, CompactDecimalFormat.CompactStyle.SHORT).apply { maximumFractionDigits = 1 } }
    val votes = remember(ratings) { ratings.map { rating -> rating.votes?.let { "${formatter.format(it)} 票" } } }
    val voteStyle = TextStyle(fontSize = 10.sp, color = color.copy(alpha = color.alpha * .72f))
    // Release UI assets are mounted on the Application, not the Activity.
    val assets = LocalContext.current.applicationContext.assets
    val sprite = remember(assets) {
        assets.open("tmdb-rating-marks.png").use { BitmapFactory.decodeStream(it).asImageBitmap() }
    }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = alignment) {
        val available = constraints.maxWidth
        val fit = remember(ratings, available, density, measurer) {
            sizes.firstOrNull { size ->
                fun width(text: String) = measurer.measure(text, size.style, softWrap = false).size.width
                with(density) {
                    val groupsWidth = ratings.indices.sumOf { index ->
                        val (mark, text) = ratings[index]
                        val markWidth = if (mark.tile == null) width(mark.abbreviation) else size.icon.dp.roundToPx()
                        val scoreWidth = width(text)
                        val scoreGroup = if (size.stacked) maxOf(markWidth, scoreWidth) else markWidth + 3.dp.roundToPx() + scoreWidth
                        maxOf(scoreGroup, votes[index]?.let { measurer.measure(it, voteStyle, softWrap = false).size.width } ?: 0)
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
            for ((index, rating) in ratings.withIndex()) {
                val label = Modifier.clearAndSetSemantics { contentDescription = "${rating.mark.name} ${rating.text}" + (rating.votes?.let { "，${it} 票" } ?: "") }
                val content: @Composable () -> Unit = {
                    RatingMark(rating.mark, size, style, sprite)
                    BasicText(rating.text, style = style, maxLines = 1, softWrap = false)
                }
                Column(label, horizontalAlignment = Alignment.CenterHorizontally) {
                    if (size.stacked) content() else Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) { content() }
                    votes[index]?.let { BasicText(it, style = voteStyle, maxLines = 1, softWrap = false) }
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
