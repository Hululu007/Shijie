package com.github.tvbox.osc.mobile.ui.home.rfw

import android.content.Context
import android.graphics.Bitmap
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.SuccessResult
import coil3.toBitmap
import com.github.tvbox.osc.mobile.ui.image.picSampleRequest
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * ImageColorExtractor.extractGradientColors 的移植：
 * palette（16 色）→ vibrant / darkVibrant / muted 组合 → HSL 提饱和、定亮度 → 三色渐变。
 * PeekPro 用的 palette_generator 本身就是 Android Palette 算法的移植，这里直接用 androidx.palette。
 */
object RfwPalette {

    private val FALLBACK = listOf(0xFF212121L, 0xFF424242L, 0xFF000000L)
    private val cache = object : LinkedHashMap<String, Deferred<List<Long>>>(64, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Deferred<List<Long>>>?): Boolean = size > 50
    }

    @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
    suspend fun extract(context: Context, url: String): List<Long> {
        val deferred = synchronized(cache) {
            cache.getOrPut(url) { GlobalScope.async(Dispatchers.Default) { compute(context.applicationContext, url) } }
        }
        return runCatching { deferred.await() }.getOrDefault(FALLBACK)
    }

    private suspend fun compute(context: Context, url: String): List<Long> {
        val request = picSampleRequest(context, url, 160) ?: return FALLBACK
        val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return FALLBACK
        val bitmap: Bitmap = runCatching { result.image.toBitmap() }.getOrNull() ?: return FALLBACK
        return withContext(Dispatchers.Default) {
            val palette = Palette.from(bitmap).maximumColorCount(16).generate()
            colorsFromPalette(palette)
        }
    }

    private fun colorsFromPalette(p: Palette): List<Long> {
        val vibrant = p.vibrantSwatch?.rgb
        val darkVibrant = p.darkVibrantSwatch?.rgb
        val muted = p.mutedSwatch?.rgb
        val dominant = p.dominantSwatch?.rgb
        val lightVibrant = p.lightVibrantSwatch?.rgb
        var c1 = vibrant ?: darkVibrant ?: dominant ?: 0xFF212121.toInt()
        var c2 = darkVibrant ?: muted ?: vibrant ?: 0xFF424242.toInt()
        if (similar(c1, c2)) c2 = muted ?: lightVibrant ?: c2
        c1 = enhance(c1, 0.35f)
        c2 = enhance(c2, 0.20f)
        val c3 = enhance(c1, 0.08f)
        return listOf(c1, c2, c3).map { it.toLong() and 0xFFFFFFFFL }
    }

    private fun similar(a: Int, b: Int): Boolean {
        val diff = abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)) +
            abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)) +
            abs((a and 0xFF) - (b and 0xFF))
        return diff < 50
    }

    /** _enhanceColorForBackground */
    private fun enhance(color: Int, lightness: Float): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        val base = if (hsl[1] < 0.3f) 0.4f else hsl[1]
        val saturation = (base * 1.5f).coerceIn(0.4f, 1.0f)
        val alpha = (color ushr 24) and 0xFF
        val rgb = ColorUtils.HSLToColor(floatArrayOf(hsl[0], saturation, lightness))
        return (alpha shl 24) or (rgb and 0x00FFFFFF)
    }
}
