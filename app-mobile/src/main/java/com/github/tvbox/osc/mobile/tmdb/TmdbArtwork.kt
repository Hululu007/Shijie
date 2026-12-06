package com.github.tvbox.osc.mobile.tmdb

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import coil3.Image
import coil3.SingletonImageLoader
import coil3.request.SuccessResult
import coil3.toBitmap
import com.github.tvbox.osc.mobile.StableImageKeys
import com.github.tvbox.osc.mobile.ui.image.picSampleRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Palette work reuses displayed Coil images; neighbouring artwork uses its normal cache. */
internal object TmdbArtwork {
    private val colors = LruCache<String, TmdbArtworkColors>(48)
    private fun key(url: String) = StableImageKeys.stableKey(url) ?: url

    fun cachedColors(url: String): TmdbArtworkColors? = colors.get(key(url))

    suspend fun colorSample(context: Context, url: String): TmdbArtworkColors? {
        cachedColors(url)?.let { return it }
        val request = picSampleRequest(context.applicationContext, url, 144) ?: return null
        val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return null
        return colorSample(url, result.image)
    }

    suspend fun colorSample(url: String, image: Image): TmdbArtworkColors? {
        cachedColors(url)?.let { return it }
        return withContext(Dispatchers.Default) {
            val bitmap = image.toBitmap()
            val readable = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return@withContext null else bitmap
            val scale = (96f / readable.width).coerceAtMost(1f)
            val sample = if (scale < 1f) Bitmap.createScaledBitmap(readable, (readable.width * scale).roundToInt().coerceAtLeast(1),
                (readable.height * scale).roundToInt().coerceAtLeast(1), true) else readable
            try {
                val pixels = IntArray(sample.width * sample.height)
                sample.getPixels(pixels, 0, sample.width, 0, 0, sample.width, sample.height)
                sampleArtworkColors(sample.width, sample.height, pixels).takeIf { it.seams.isNotEmpty() }?.also { colors.put(key(url), it) }
            } finally {
                if (sample !== readable) sample.recycle()
                if (readable !== bitmap) readable.recycle()
            }
        }
    }
}
