package com.github.tvbox.osc.mobile.tmdb

import androidx.compose.ui.graphics.Color

internal data class TmdbArtworkColors(val palette: List<Color>, val seams: Map<Float, Color>)

/** A single small raster supplies the palette and every visible-bottom crop. */
internal fun sampleArtworkColors(width: Int, height: Int, pixels: IntArray): TmdbArtworkColors {
    if (width <= 0 || height <= 0 || pixels.size < width.toLong() * height) return TmdbArtworkColors(emptyList(), emptyMap())
    val counts = HashMap<Int, Long>()
    val step = maxOf(1, width / 48)
    for (y in 0 until height step step) for (x in 0 until width step step) {
        val pixel = pixels[y * width + x]
        val alpha = pixel ushr 24
        if (alpha == 0) continue
        val key = (((pixel shr 16) and 255) shr 3 shl 10) or
            (((pixel shr 8) and 255) shr 3 shl 5) or ((pixel and 255) shr 3)
        counts[key] = (counts[key] ?: 0L) + alpha
    }
    val palette = counts.entries.sortedByDescending { it.value }.take(24).map { (key, _) ->
        Color(red = (((key shr 10) and 31) shl 3) / 255f,
            green = (((key shr 5) and 31) shl 3) / 255f, blue = ((key and 31) shl 3) / 255f)
    }.sortedByDescending { color ->
        val max = maxOf(color.red, color.green, color.blue)
        (max - minOf(color.red, color.green, color.blue)) * .6f + max * .4f
    }.take(4)
    val seams = buildMap {
        for (bucket in 3..20) {
            val fraction = bucket / 20f
            val end = (height * fraction).toInt().coerceIn(1, height)
            val start = (end - height * .12f).toInt().coerceIn(0, end - 1)
            var red = 0L
            var green = 0L
            var blue = 0L
            var weight = 0L
            for (y in start until end) for (x in 0 until width) {
                val pixel = pixels[y * width + x]
                val alpha = pixel ushr 24
                red += ((pixel shr 16) and 255) * alpha.toLong()
                green += ((pixel shr 8) and 255) * alpha.toLong()
                blue += (pixel and 255) * alpha.toLong()
                weight += alpha
            }
            if (weight > 0) put(fraction, Color(
                red = (red.toFloat() / weight * .45f) / 255f,
                green = (green.toFloat() / weight * .38f) / 255f,
                blue = (blue.toFloat() / weight * .38f) / 255f,
            ))
        }
    }
    return TmdbArtworkColors(palette, seams)
}
