package com.github.tvbox.osc.mobile.tmdb

import android.content.Context
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.fetch.SourceFetchResult
import coil3.network.DeDupeConcurrentRequestStrategy
import coil3.network.HttpException
import coil3.request.Options
import coil3.toUri
import com.github.tvbox.osc.mobile.StableImageKeys
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/** Encoded originals for the detail WebView and palette sampler, shared with native Coil requests. */
@OptIn(ExperimentalCoilApi::class)
internal object TmdbArtwork {
    private val concurrent = DeDupeConcurrentRequestStrategy()
    private val imageTypes = setOf("image/jpeg", "image/png", "image/webp", "image/avif", "image/gif", "image/svg+xml")

    suspend fun open(context: Context, url: String): SourceFetchResult {
        val app = context.applicationContext
        val loader = SingletonImageLoader.get(app)
        val key = StableImageKeys.stableKey(url) ?: url
        return concurrent.apply(key) {
            val options = Options(app, diskCacheKey = key)
            val fetcher = loader.components.newFetcher(url.toUri(), options, loader)?.first
                ?: throw IOException("No image fetcher")
            val result = try {
                fetcher.fetch() as? SourceFetchResult ?: throw IOException("Missing image source")
            } catch (e: HttpException) {
                // A proxy can temporarily return a cacheable 404 for a real image.
                loader.diskCache?.remove(key)
                throw e
            }
            if (result.mimeType !in imageTypes) {
                result.source.close()
                loader.diskCache?.remove(key)
                throw IOException("Unexpected image type")
            }
            result
        } as SourceFetchResult
    }

    /** WebView owns this stream and closes it when it finishes or abandons a request. */
    fun stream(result: SourceFetchResult): InputStream {
        val source = result.source
        return try {
            object : FilterInputStream(source.source().inputStream()) {
                override fun close() = source.close()
            }
        } catch (e: Exception) {
            source.close()
            throw e
        }
    }
}
