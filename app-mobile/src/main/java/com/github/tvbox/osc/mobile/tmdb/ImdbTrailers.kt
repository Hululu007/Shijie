package com.github.tvbox.osc.mobile.tmdb

import android.util.Log
import com.github.tvbox.osc.mobile.data.network.awaitTextResponse
import com.github.tvbox.osc.util.OkGoHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.MediaType
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

internal data class ImdbTrailer(
    val videoId: String,
    val titleId: String,
    val title: String,
    val thumbnailUrl: String?,
    val durationSeconds: Int?,
)

internal data class ImdbTrailerSource(val url: String, val mimeType: String, val height: Int?)

internal object ImdbTrailers {
    private val titleIdPattern = Regex("tt[0-9]+")
    private val videoIdPattern = Regex("vi[0-9]+")
    private val resolution = Regex("""(\d{3,4})p""", RegexOption.IGNORE_CASE)
    private val imageHosts = setOf("m.media-amazon.com", "images-na.ssl-images-amazon.com", "ia.media-imdb.com")
    private val jsonType = MediaType.parse("application/json; charset=utf-8")
    private val client by lazy {
        OkHttpClient.Builder()
            .dns(OkGoHelper.getDefaultClient()?.dns() ?: Dns.SYSTEM)
            .proxySelector(OkGoHelper.proxySelector())
            .proxyAuthenticator(OkGoHelper.proxyAuthenticator())
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    // Only the external-id lookup goes to TMDB. Never forward its bearer token to IMDb.
    suspend fun list(tmdbId: Int, isMovie: Boolean): List<ImdbTrailer> = available {
        if (tmdbId <= 0) return@available emptyList()
        val ids = if (isMovie) TmdbApi.getMovieExternalIds(tmdbId) else TmdbApi.getTvExternalIds(tmdbId)
        ids.imdbId?.let { fromTitle(it) }.orEmpty()
    }

    internal suspend fun fromTitle(titleId: String): List<ImdbTrailer> = available {
        if (!titleIdPattern.matches(titleId)) return@available emptyList()
        val key = "/imdb/trailers/$titleId"
        val strip = TmdbResponseCache.get(key, key) {
            val data = query("TitleTrailers", TITLE_TRAILERS, titleId)
            val strip = data.getJSONObject("title").getJSONObject("videoStrip")
            strip.getJSONArray("edges")
            strip.toString()
        }
        parseTrailers(titleId, JSONObject(strip))
    }

    suspend fun sources(trailer: ImdbTrailer): List<ImdbTrailerSource> = available {
        if (!videoIdPattern.matches(trailer.videoId)) return@available emptyList()
        parseSources(query("VideoPlayback", VIDEO_PLAYBACK, trailer.videoId).getJSONObject("video"))
    }

    internal fun parseTrailers(titleId: String, videoStrip: JSONObject): List<ImdbTrailer> {
        val edges = videoStrip.getJSONArray("edges")
        return buildList {
            for (i in 0 until edges.length()) {
                val video = edges.optJSONObject(i)?.optJSONObject("node") ?: continue
                val id = video.optString("id")
                val type = video.optJSONObject("contentType")?.optString("id")?.substringAfterLast('.')
                if (!videoIdPattern.matches(id) || !type.equals("trailer", ignoreCase = true)) continue
                val title = video.optJSONObject("name")?.optStringOrNull("value")?.takeIf { it.isNotBlank() } ?: "预告片"
                val image = video.optJSONObject("thumbnail")?.optStringOrNull("url")?.let { HttpUrl.parse(it) }
                    ?.takeIf { it.isHttps && it.host() in imageHosts }?.toString()
                val seconds = video.optJSONObject("runtime")?.optInt("value")?.takeIf { it > 0 }
                add(ImdbTrailer(id, titleId, title, image, seconds))
            }
        }.distinctBy { it.videoId }
    }

    internal fun parseSources(video: JSONObject): List<ImdbTrailerSource> {
        val urls = video.getJSONArray("playbackURLs")
        return buildList {
            for (i in 0 until urls.length()) {
                val source = urls.optJSONObject(i) ?: continue
                val url = HttpUrl.parse(source.optString("url")) ?: continue
                if (!url.isHttps || url.port() != 443 || !url.host().endsWith(".media-imdb.com") ||
                    url.encodedUsername().isNotEmpty() || url.encodedPassword().isNotEmpty()) continue
                val mime = when {
                    source.optString("videoMimeType").equals("MP4", true) || url.encodedPath().endsWith(".mp4", true) -> "video/mp4"
                    url.encodedPath().endsWith(".m3u8", true) -> "application/vnd.apple.mpegurl"
                    else -> continue
                }
                val label = source.optJSONObject("displayName")?.optString("value").orEmpty()
                add(ImdbTrailerSource(url.toString(), mime, resolution.find(label)?.groupValues?.get(1)?.toIntOrNull()))
            }
        }.distinctBy { it.url }.sortedWith(compareByDescending<ImdbTrailerSource> { it.mimeType == "video/mp4" }.thenByDescending { it.height ?: 0 })
    }

    private suspend fun query(operation: String, document: String, id: String): JSONObject {
        val payload = JSONObject().put("operationName", operation).put("query", document).put("variables", JSONObject().put("id", id))
        val request = Request.Builder().url("https://graphql.prod.api.imdb.a2z.com/")
            .header("Accept", "application/json")
            .header("User-Agent", "Koreplay/IMDbTrailers")
            .post(RequestBody.create(jsonType, payload.toString())).build()
        val response = client.newCall(request).awaitTextResponse()
        if (!response.isSuccessful) {
            Log.w("ImdbTrailers", "$operation returned HTTP ${response.code}")
            throw IOException("IMDb HTTP ${response.code}")
        }
        return JSONObject(response.body).getJSONObject("data")
    }

    private suspend fun <T> available(load: suspend () -> List<T>): List<T> = withContext(Dispatchers.IO) {
        try {
            load()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    private const val TITLE_TRAILERS = """query TitleTrailers(${'$'}id: ID!) {
      title(id: ${'$'}id) {
        videoStrip(first: 20, filter: {types: [TRAILER]}, sort: {by: DATE, order: DESC}) {
          edges { node { id contentType { id } name { value } thumbnail { url } runtime { value } } }
        }
      }
    }"""
    private const val VIDEO_PLAYBACK = """query VideoPlayback(${'$'}id: ID!) {
      video(id: ${'$'}id) { playbackURLs { url displayName { value } videoMimeType } }
    }"""
}
