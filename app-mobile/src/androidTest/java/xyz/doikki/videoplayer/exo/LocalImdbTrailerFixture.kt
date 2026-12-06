package xyz.doikki.videoplayer.exo

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.SimpleCache

/** Writes a unique local clip through the actual playback cache, with no network transport. */
internal object LocalImdbTrailerFixture {
    fun seed(context: Context, videoId: String, bytes: ByteArray): Entry {
        require(videoId.matches(Regex("vi[0-9]+")))
        val key = "https://fixture.media-imdb.com/$videoId/local.mp4"
        val owner = ImdbTrailerMediaCache.get(context)
        val source = owner.playbackFactory(key, Uri.parse(key), DataSource.Factory { ByteArrayDataSource(bytes) }, false).createDataSource()
        try {
            source.open(DataSpec.Builder().setUri(key).build())
            val buffer = ByteArray(16 * 1024)
            while (source.read(buffer, 0, buffer.size) != C.RESULT_END_OF_INPUT) Unit
        } finally {
            source.close()
        }
        check(ImdbTrailerMediaCache.completeSources(context, videoId).contains("$key#imdb-trailer-cache")) {
            "The local trailer did not become a complete playback cache entry"
        }
        return Entry(owner, key)
    }

    class Entry internal constructor(private val owner: ImdbTrailerMediaCache, private val key: String) : AutoCloseable {
        override fun close() {
            // There is no public single-entry removal API. Reflect only the unique test key;
            // do not call clear(), which would delete the user's unrelated cached trailers.
            synchronized(owner) {
                val type = ImdbTrailerMediaCache::class.java
                val users = type.getDeclaredField("users").apply { isAccessible = true }.get(owner) as Map<*, *>
                if (users.containsKey(key)) {
                    @Suppress("UNCHECKED_CAST")
                    val pending = type.getDeclaredField("pendingRemoval").apply { isAccessible = true }.get(owner) as MutableSet<String>
                    pending.add(key)
                } else {
                    val cache = type.getDeclaredField("cache").apply { isAccessible = true }.get(owner) as? SimpleCache
                    cache?.removeResource(key)
                }
            }
        }
    }
}
