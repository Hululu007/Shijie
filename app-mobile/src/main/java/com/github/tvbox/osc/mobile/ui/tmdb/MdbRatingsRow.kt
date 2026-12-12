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
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

private const val DOUBAN_TILE = -1

private data class Mark(val name: String, val suffix: String, val tile: Int? = null, val abbreviation: String = name)

// The positions correspond to the six marks shared with the portrait detail page.
private val marks = mapOf(
    "douban" to Mark("豆瓣", "/10", DOUBAN_TILE, abbreviation = "豆"),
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

private data class RatingSize(val font: Int, val icon: Int, val gap: Int, val rowGap: Int = 6) {
    val style = TextStyle(fontSize = font.sp, fontWeight = FontWeight.Medium)
    val badgeStyle = TextStyle(fontSize = (font - 1.5f).sp, fontWeight = FontWeight.SemiBold)
}

// 优先单行舒适排布；单行放不下时保持「图标/简称 + 分数」横向成对，自动折成均衡多行，避免堆叠挤压。
private val singleLineSizes = listOf(
    RatingSize(13, 14, 10),
    RatingSize(12, 13, 8),
)
private val wrappedSize = RatingSize(12, 13, 10, rowGap = 6)

private data class RatingLayout(val size: RatingSize, val lines: List<List<Int>>)

/**
 * 将一组评分项按可用宽度折行，尽量让各行宽度均衡（例如 9 项优先 5+4，而不是 7+2）。
 */
internal fun partitionRatingLines(itemWidths: List<Int>, gapPx: Int, maxWidthPx: Int): List<List<Int>> {
    if (itemWidths.isEmpty()) return emptyList()
    val greedy = greedyLines(itemWidths, gapPx, maxWidthPx)
    if (greedy.size <= 1) return greedy
    if (greedy.size == 2) {
        val n = itemWidths.size
        val prefix = IntArray(n + 1)
        for (i in 0 until n) prefix[i + 1] = prefix[i] + itemWidths[i]
        fun lineWidth(start: Int, end: Int): Int =
            prefix[end] - prefix[start] + (end - start - 1).coerceAtLeast(0) * gapPx
        var bestSplit = greedy[0].size
        var bestDiff = Int.MAX_VALUE
        for (split in 1 until n) {
            val first = lineWidth(0, split)
            val second = lineWidth(split, n)
            if (first <= maxWidthPx && second <= maxWidthPx) {
                val diff = abs(first - second)
                // 差值相同时优先让第一行稍宽，居中视觉更稳
                if (diff < bestDiff || (diff == bestDiff && first >= second)) {
                    bestDiff = diff
                    bestSplit = split
                }
            }
        }
        return listOf((0 until bestSplit).toList(), (bestSplit until n).toList())
    }
    return greedy
}

private fun greedyLines(itemWidths: List<Int>, gapPx: Int, maxWidthPx: Int): List<List<Int>> {
    val lines = mutableListOf<MutableList<Int>>()
    var current = mutableListOf<Int>()
    var currentWidth = 0
    for (index in itemWidths.indices) {
        val w = itemWidths[index]
        val nextWidth = if (current.isEmpty()) w else currentWidth + gapPx + w
        if (current.isNotEmpty() && nextWidth > maxWidthPx) {
            lines += current
            current = mutableListOf(index)
            currentWidth = w
        } else {
            current += index
            currentWidth = nextWidth
        }
    }
    if (current.isNotEmpty()) lines += current
    return lines
}

private fun Alignment.horizontalAlignment(): Alignment.Horizontal = when (this) {
    Alignment.TopStart, Alignment.CenterStart, Alignment.BottomStart -> Alignment.Start
    Alignment.TopEnd, Alignment.CenterEnd, Alignment.BottomEnd -> Alignment.End
    is BiasAlignment -> Alignment.Horizontal { size, space, layoutDirection ->
        val resolvedBias = if (layoutDirection == LayoutDirection.Ltr) horizontalBias else -horizontalBias
        ((space - size) / 2f * (1f + resolvedBias)).roundToInt()
    }
    else -> Alignment.CenterHorizontally
}

@Composable
internal fun MdbRatingsRow(
    items: JSONArray, color: Color, modifier: Modifier, alignment: Alignment, showVotes: Boolean = false,
    showDenominators: Boolean = true,
) {
    val ratings = remember(items, showVotes, showDenominators) { items.toRatings(showVotes, showDenominators) }
    val formatter = remember { CompactDecimalFormat.getInstance(Locale.US, CompactDecimalFormat.CompactStyle.SHORT).apply { maximumFractionDigits = 1 } }
    val votes = remember(ratings) { ratings.map { rating -> rating.votes?.let { "${formatter.format(it)} 票" } } }
    val voteStyle = TextStyle(fontSize = 10.sp, color = color.copy(alpha = color.alpha * .72f))
    val sprite = rememberRatingMarks()
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = alignment) {
        val available = constraints.maxWidth
        val layout = remember(ratings, available, density, measurer, sprite) {
            fun measureItems(size: RatingSize): List<Int> = with(density) {
                val innerGap = 3.dp.roundToPx()
                ratings.indices.map { index ->
                    val (mark, text) = ratings[index]
                    val markWidth = if (mark.tile == DOUBAN_TILE || (mark.tile != null && sprite != null)) {
                        size.icon.dp.roundToPx()
                    } else {
                        measurer.measure(mark.abbreviation, size.badgeStyle, softWrap = false).size.width
                    }
                    val scoreWidth = measurer.measure(text, size.style, softWrap = false).size.width
                    // 留 1px 容差避免文字像素取整导致换行/裁切
                    val scoreGroup = markWidth + innerGap + scoreWidth + 1
                    maxOf(scoreGroup, votes[index]?.let { measurer.measure(it, voteStyle, softWrap = false).size.width + 1 } ?: 0)
                }
            }
            val single = singleLineSizes.firstNotNullOfOrNull { size ->
                val widths = measureItems(size)
                val gapPx = with(density) { size.gap.dp.roundToPx() }
                val total = widths.sum() + (ratings.size - 1).coerceAtLeast(0) * gapPx
                if (total <= available) RatingLayout(size, listOf(ratings.indices.toList())) else null
            }
            single ?: run {
                val widths = measureItems(wrappedSize)
                val gapPx = with(density) { wrappedSize.gap.dp.roundToPx() }
                RatingLayout(wrappedSize, partitionRatingLines(widths, gapPx, available))
            }
        }
        val size = layout.size
        val style = size.style.copy(color = color)
        val badgeStyle = size.badgeStyle.copy(color = color.copy(alpha = color.alpha * .72f))
        Column(
            horizontalAlignment = alignment.horizontalAlignment(),
            verticalArrangement = Arrangement.spacedBy(size.rowGap.dp),
        ) {
            for (line in layout.lines) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(size.gap.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (index in line) {
                        val rating = ratings[index]
                        val label = Modifier.clearAndSetSemantics {
                            contentDescription = "${rating.mark.name} ${rating.text}" + (rating.votes?.let { "，${it} 票" } ?: "")
                        }
                        Column(label, horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RatingMark(rating.mark, size, badgeStyle, sprite)
                                BasicText(rating.text, style = style, maxLines = 1, softWrap = false)
                            }
                            votes[index]?.let { BasicText(it, style = voteStyle, maxLines = 1, softWrap = false) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RatingMark(mark: Mark, sizing: RatingSize, badgeStyle: TextStyle, sprite: ImageBitmap?) {
    val tile = mark.tile
    when {
        tile == DOUBAN_TILE -> DoubanLogoBadge(sizing.icon.dp)
        tile == null || sprite == null -> BasicText(mark.abbreviation, style = badgeStyle, maxLines = 1, softWrap = false)
        else -> Canvas(Modifier.size(sizing.icon.dp)) {
            drawImage(sprite, srcOffset = IntOffset(tile * sprite.height, 0), srcSize = IntSize(sprite.height, sprite.height),
                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
        }
    }
}
