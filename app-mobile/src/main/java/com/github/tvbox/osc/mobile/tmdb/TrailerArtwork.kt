package com.github.tvbox.osc.mobile.tmdb

import android.content.Context
import android.graphics.BitmapFactory
import coil3.SingletonImageLoader
import com.github.tvbox.osc.util.OkGoHelper
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Encoded trailer thumbnails share the app's image-cache quota and clear action. */
internal object TrailerArtwork {
    data class Image(val bytes: ByteArray, val mime: String)

    private const val MAX_BYTES = 2L * 1024 * 1024
    private val client by lazy {
        OkHttpClient.Builder()
            .proxySelector(OkGoHelper.proxySelector())
            .proxyAuthenticator(OkGoHelper.proxyAuthenticator())
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    fun cover(context: Context, videoId: String): Image? =
        load(context, "youtube/$videoId", "https://img.youtube.com/vi/$videoId/hqdefault.jpg")

    fun backdrop(context: Context, path: String): Image? =
        load(context, "tmdb/w500$path", TmdbApi.getImageUrl(path, "w500"))

    internal fun load(context: Context, key: String, url: String): Image? {
        val cache = SingletonImageLoader.get(context.applicationContext).diskCache
        val cacheKey = "portrait-trailer/$key"
        if (cache != null) {
            try {
                cache.openSnapshot(cacheKey)?.use { snapshot ->
                    val bytes = cache.fileSystem.read(snapshot.data) { readByteArray() }
                    identify(bytes)?.let { return it }
                }
            } catch (_: IOException) { /* A missing cache file can be downloaded again. */ }
        }
        val request = Request.Builder().url(url).header("Accept", "image/jpeg,image/webp,image/png").build()
        val image = client.newCall(request).execute().use { response ->
            val body = response.body() ?: return null
            if (!response.isSuccessful || body.contentLength() > MAX_BYTES) return null
            val source = body.source()
            if (source.request(MAX_BYTES + 1)) return null
            val candidate = identify(source.readByteArray()) ?: return null
            // Check that the pixels decode before persisting a successful HTTP response.
            val preview = BitmapFactory.decodeByteArray(candidate.bytes, 0, candidate.bytes.size,
                BitmapFactory.Options().apply { inSampleSize = 4 }) ?: return null
            preview.recycle()
            candidate
        }
        if (cache != null) {
            try {
                cache.openEditor(cacheKey)?.let { editor ->
                    try {
                        cache.fileSystem.write(editor.data) { write(image.bytes) }
                        editor.commit()
                    } catch (e: IOException) {
                        editor.abort()
                        throw e
                    }
                }
            } catch (_: IOException) { /* Display the downloaded image even when storage is full. */ }
        }
        return image
    }

    private fun identify(bytes: ByteArray): Image? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val mime = bounds.outMimeType ?: return null
        if (mime !in setOf("image/jpeg", "image/png", "image/webp", "image/avif") ||
            bounds.outWidth !in 1..2048 || bounds.outHeight !in 1..2048) return null
        return Image(bytes, mime)
    }
}
