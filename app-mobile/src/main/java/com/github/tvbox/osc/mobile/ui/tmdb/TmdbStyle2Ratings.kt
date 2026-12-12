package com.github.tvbox.osc.mobile.ui.tmdb

import android.icu.text.CompactDecimalFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

private val ratingTiles = mapOf("imdb" to 0, "trakt" to 1, "tmdb" to 2, "letterboxd" to 3, "tomatoes" to 4, "popcorn" to 5)

private data class HeroRating(val source: String, val value: String, val suffix: String, val votes: String) {
    fun score(scale: Float): AnnotatedString = buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(value) }
        withStyle(SpanStyle(fontSize = (9 * scale).sp, color = Color.White.copy(alpha = .75f))) { append(suffix) }
    }
}

private data class HeroRatingFit(val scale: Float, val gap: Int, val padding: Int, val widths: List<Int>)

@Composable
internal fun Style2HeroRatings(items: JSONArray, tmdbVote: Double?, landscape: Boolean, compact: Boolean) {
    if (items.length() == 0) {
        Row(Modifier.fillMaxWidth().padding(top = if (compact) 8.dp else 12.dp),
            horizontalArrangement = if (landscape) Arrangement.Start else Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Text("TMDB", color = Color(0xFF74C9BD), fontSize = 8.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-.35).sp)
            Text(tmdbVote?.takeIf { it > 0 }?.let { "${(it * 10).roundToInt()}%" } ?: "暂无评分", color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
        }
        return
    }
    val formatter = remember { CompactDecimalFormat.getInstance(Locale.US, CompactDecimalFormat.CompactStyle.SHORT).apply { maximumFractionDigits = 1 } }
    val ratings = remember(items, formatter) {
        buildList {
            repeat(items.length()) { index ->
                val item = items.optJSONObject(index) ?: return@repeat
                val source = item.optString("source")
                val value = item.opt("value") as? Number ?: return@repeat
                val suffix = if (item.optBoolean("normalized")) "%" else when (source) { "douban", "imdb", "tmdb", "letterboxd" -> ""; else -> "%" }
                val votes = item.optLong("votes", -1)
                add(HeroRating(source, JSONObject.numberToString(value), suffix,
                    if (votes >= 0) "${formatter.format(votes)} ${if (votes == 1L) "vote" else "votes"}" else ""))
            }
        }
    }
    if (ratings.isEmpty()) return
    val sprite = rememberRatingMarks()
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val textStyle = LocalTextStyle.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = if (compact) 6.dp else 8.dp),
        contentAlignment = if (landscape) Alignment.CenterStart else Alignment.Center) {
        val available = constraints.maxWidth
        val fit = remember(ratings, sprite, measurer, density, textStyle, available) {
            with(density) {
                fun widths(scale: Float): List<Int> {
                    val scoreStyle = textStyle.copy(fontSize = (13 * scale).sp, lineHeight = (17 * scale).sp)
                    val sourceStyle = textStyle.copy(fontSize = (9 * scale).sp, lineHeight = (17 * scale).sp)
                    val voteStyle = textStyle.copy(fontSize = (9 * scale).sp, lineHeight = (11 * scale).sp)
                    return ratings.map { rating ->
                        val mark = if (rating.source == "douban" || (sprite != null && ratingTiles[rating.source] != null)) (15 * scale).dp.roundToPx()
                            else measurer.measure(rating.source, sourceStyle, softWrap = false, maxLines = 1).size.width
                        val score = measurer.measure(rating.score(scale), scoreStyle, softWrap = false, maxLines = 1).size.width
                        val votes = measurer.measure(rating.votes, voteStyle, softWrap = false, maxLines = 1).size.width
                        // Text can round its constrained paragraph differently from an unconstrained measurement.
                        maxOf(mark + (3 * scale).dp.roundToPx() + score, votes) + 1
                    }
                }
                val gaps = (ratings.size - 1).coerceAtLeast(1)
                val minGap = 2.dp.roundToPx()
                var padding = 2.dp.roundToPx()
                var scale = 1f
                var widths = widths(scale)
                // Keep the original type size while first reclaiming gaps and item padding.
                val gap = ((available - widths.sum() - padding * 2 * ratings.size) / gaps).coerceIn(minGap, 14.dp.roundToPx())
                if (widths.sum() + padding * 2 * ratings.size + gap * (ratings.size - 1) > available) {
                    padding = ((available - widths.sum() - minGap * (ratings.size - 1)) / (2 * ratings.size)).coerceIn(0, padding)
                }
                val budget = (available - padding * 2 * ratings.size - gap * (ratings.size - 1)).coerceAtLeast(1)
                // Re-measure after scaling: glyph hinting and pixel rounding are not proportional.
                while (widths.sum() > budget && scale > .01f) {
                    scale *= budget.toFloat() / widths.sum() * .98f
                    widths = widths(scale)
                }
                HeroRatingFit(scale, gap, padding, widths)
            }
        }
        val scale = fit.scale
        val scoreStyle = textStyle.copy(color = Color.White, fontSize = (13 * scale).sp, lineHeight = (17 * scale).sp)
        val sourceStyle = textStyle.copy(color = Color.White.copy(alpha = .75f), fontSize = (9 * scale).sp, lineHeight = (17 * scale).sp)
        val voteStyle = textStyle.copy(color = Color.White.copy(alpha = .72f), fontSize = (9 * scale).sp, lineHeight = (11 * scale).sp)
        // Annotated text keeps measurement and rendering on the same paragraph layout path.
        Row(horizontalArrangement = Arrangement.spacedBy(with(density) { fit.gap.toDp() }), verticalAlignment = Alignment.CenterVertically) {
            ratings.forEachIndexed { index, rating ->
                Column(Modifier.width(with(density) { (fit.widths[index] + fit.padding * 2).toDp() })
                    .padding(horizontal = with(density) { fit.padding.toDp() }), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(horizontalArrangement = Arrangement.spacedBy((3 * scale).dp), verticalAlignment = Alignment.CenterVertically) {
                        val tile = ratingTiles[rating.source]
                        if (rating.source == "douban") {
                            DoubanLogoBadge((15 * scale).dp)
                        } else if (sprite != null && tile != null) {
                            Canvas(Modifier.size((15 * scale).dp)) {
                                drawImage(sprite, srcOffset = IntOffset(tile * sprite.height, 0), srcSize = IntSize(sprite.height, sprite.height),
                                    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                            }
                        } else Text(AnnotatedString(rating.source), style = sourceStyle, maxLines = 1, softWrap = false)
                        Text(rating.score(scale), style = scoreStyle, maxLines = 1, softWrap = false)
                    }
                    Text(AnnotatedString(rating.votes), style = voteStyle, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = (2 * scale).dp))
                }
            }
        }
    }
}
