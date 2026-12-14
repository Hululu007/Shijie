package com.github.tvbox.osc.mobile.data

import android.util.LruCache
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class SegmentMedia(
    val id: Int, val movie: Boolean, val sourceKey: String?, val line: PlaySource,
    val title: String, val index: Int
) {
    fun enabled() = id > 0 && TmdbStore.segmentMatchActive && TmdbStore.isSourceMatchEnabled(sourceKey)
}

internal object SegmentRepository {
    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
    }
    private data class Entry(val body: JSONObject?, val expires: Long)
    private val cache = LruCache<String, Entry>(160)
    private val locks = Array(32) { Mutex() }
    private val cooldown = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private class RetryableLookup(cause: Throwable? = null) : Exception(cause)

    private suspend fun query(url: String, media: SegmentMedia): JSONObject? =
        locks[url.hashCode() and 31].withLock {
            val now = System.currentTimeMillis()
            val host = url.substringBefore('?')
            cache.get(url)?.takeIf { it.expires > now }?.let { return@withLock it.body }
            if (!media.enabled() || now < (cooldown[host] ?: 0)) return@withLock null
            var cacheable = false
            var ttl = 0L
            val body = try {
                client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    when (response.code()) {
                        200 -> JSONObject(response.body()!!.string()).also {
                            cacheable = true
                            ttl = if (listOf("intro", "recap", "outro", "credits", "preview", "post_credits")
                                    .any { key -> !it.isNull(key) }) 604800000L else 86400000L
                        }
                        404 -> { cacheable = true; ttl = 86400000L; null }
                        429 -> {
                            cooldown[host] = now + (response.header("Retry-After")?.toLongOrNull() ?: 60L)
                                .coerceIn(1, 86400) * 1000
                            throw RetryableLookup()
                        }
                        in 500..599 -> throw RetryableLookup()
                        else -> null
                    }
                }
            } catch (error: java.io.IOException) {
                throw RetryableLookup(error)
            } catch (error: org.json.JSONException) {
                throw RetryableLookup(error)
            }
            currentCoroutineContext().ensureActive()
            // Only conclusive answers belong in the cache. A timeout or an upstream 5xx
            // must not turn into a day-long "this episode has no segments" result.
            if (cacheable) cache.put(url, Entry(body, now + ttl))
            body
        }

    suspend fun fetch(media: SegmentMedia, duration: Long?): List<Segment> = withContext(Dispatchers.IO) {
        if (!media.enabled()) return@withContext emptyList()
        val episode = media.line.episodes.getOrNull(media.index) ?: return@withContext emptyList()
        if (Regex("花絮|预告|特辑|特别篇|[上下]篇|[上下]集?$|trailer|extras", RegexOption.IGNORE_CASE)
                .containsMatchIn(episode.name)) return@withContext emptyList()
        val coordinate = if (media.movie) null else {
            val seasons = TmdbApi.getTvDetail(media.id).seasons.filter { (it.episodeCount ?: 0) > 0 }.sortedBy { it.seasonNumber }
            val coords = sourceEpisodeCoordinates(seasons, media.line, media.title, TmdbStore.selectedSeasonFor(media.id), false)
            val match = coords.getOrNull(media.index) ?: return@withContext emptyList()
            val count = seasons.find { it.seasonNumber == match.season }?.episodeCount ?: return@withContext emptyList()
            if (match.season <= 0 || (match.number ?: 0) !in 1..count ||
                coords.count { it?.season == match.season && it.number == match.number } != 1) return@withContext emptyList()
            match
        }
        val suffix = coordinate?.let { "&season=${it.season}&episode=${it.number}" }.orEmpty()
        fun valid(body: JSONObject?): JSONObject? = body?.takeIf {
            it.optString("type", it.optString("media_type", if (media.movie) "movie" else "tv")) ==
                (if (media.movie) "movie" else "tv") && (coordinate == null ||
                (it.optInt("season") == coordinate.season && it.optInt("episode") == coordinate.number))
        }
        val primary = async {
            if (duration == null) Result.success(null) else try {
                Result.success(valid(query("https://api.theintrodb.org/v4/media?tmdb_id=${media.id}$suffix&duration_ms=$duration", media)))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure<JSONObject?>(error)
            }
        }
        val secondary = async {
            try {
                val ids = if (media.movie) TmdbApi.getMovieExternalIds(media.id) else TmdbApi.getTvExternalIds(media.id)
                val imdb = ids.imdbId?.takeIf { it.matches(Regex("tt[0-9]+")) }
                if (imdb == null) Result.success(null) else {
                    val params = if (media.movie) "&is_movie=true" else suffix
                    Result.success(valid(query("https://api.introdb.app/segments?imdb_id=$imdb$params", media))
                        ?.takeIf { it.optString("imdb_id") == imdb })
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure<JSONObject?>(error)
            }
        }
        val primaryBody = primary.await()
        val secondaryBody = secondary.await()
        val result = segmentRules(primaryBody.getOrNull(), secondaryBody.getOrNull(), duration ?: 0L, media.movie)
        if (result.isEmpty() && (primaryBody.isFailure || secondaryBody.isFailure)) {
            throw RetryableLookup((primaryBody.exceptionOrNull() ?: secondaryBody.exceptionOrNull()))
        }
        result
    }
}
