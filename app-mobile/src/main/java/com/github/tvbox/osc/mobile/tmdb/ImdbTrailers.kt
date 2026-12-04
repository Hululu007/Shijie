package com.github.tvbox.osc.mobile.tmdb

import android.util.Log
import com.github.tvbox.osc.mobile.data.network.awaitTextResponse
import com.github.tvbox.osc.util.OkGoHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.Dns
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException
import java.time.Duration
import java.time.format.DateTimeParseException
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
    private val imdbSite = requireNotNull(HttpUrl.parse("https://www.imdb.com/"))
    private val titlePagePath = Regex("/title/(tt[0-9]+)/?")
    private val videoPagePath = Regex("/video/(?:imdb/)?(vi[0-9]+)/?")
    private val titleTypes = setOf("Movie", "TVMovie", "TVSeries", "TVEpisode")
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
            withPublicPageFallback({
                val data = query("TitleTrailers", TITLE_TRAILERS, titleId)
                data.getJSONObject("title").getJSONObject("videoStrip").apply { getJSONArray("edges") }
            }) {
                titlePageStrip(titleId, readPage("title", titleId))
            }.toString()
        }
        parseTrailers(titleId, JSONObject(strip))
    }

    suspend fun sources(trailer: ImdbTrailer): List<ImdbTrailerSource> = available {
        if (!videoIdPattern.matches(trailer.videoId)) return@available emptyList()
        withPublicPageFallback({
            parseSources(query("VideoPlayback", VIDEO_PLAYBACK, trailer.videoId).getJSONObject("video"))
        }) {
            videoPageSources(trailer.videoId, readPage("video", trailer.videoId))
        }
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
                val mimeHint = source.optStringOrNull("videoMimeType") ?: source.optString("mimeType")
                val mime = when (mimeHint.lowercase()) {
                    "mp4", "video/mp4" -> "video/mp4"
                    "hls", "m3u8", "application/vnd.apple.mpegurl", "application/x-mpegurl" -> "application/vnd.apple.mpegurl"
                    else -> when {
                        url.encodedPath().endsWith(".mp4", true) -> "video/mp4"
                        url.encodedPath().endsWith(".m3u8", true) -> "application/vnd.apple.mpegurl"
                        else -> continue
                    }
                }
                val label = source.optJSONObject("displayName")?.optString("value").orEmpty()
                add(ImdbTrailerSource(url.toString(), mime, resolution.find(label)?.groupValues?.get(1)?.toIntOrNull()))
            }
        }.distinctBy { it.url }.sortedWith(compareByDescending<ImdbTrailerSource> { it.mimeType == "video/mp4" }.thenByDescending { it.height ?: 0 })
    }

    // The title page features a subset of the catalogue. Only inspect video fields belonging
    // to this title, since the same document also contains recommendations and advertisements.
    internal fun titlePageStrip(titleId: String, html: String): JSONObject {
        val doc = Jsoup.parse(html)
        val fold = doc.pageProps()?.optJSONObject("aboveTheFoldData")?.takeIf { it.optString("id") == titleId }
        val featured = fold?.optJSONObject("primaryVideos")?.optJSONArray("edges")
        val titles = doc.matchingTitles(titleId).toList()
        if (featured == null && titles.isEmpty()) throw IOException("IMDb title metadata missing")

        val nodes = linkedMapOf<String, JSONObject>()
        val typedIds = mutableSetOf<String>()
        for (edge in jsonObjects(featured)) {
            val video = edge.optJSONObject("node") ?: continue
            val id = video.optString("id").takeIf(videoIdPattern::matches) ?: continue
            val content = video.optJSONObject("contentType") ?: continue
            val type = content.optStringOrNull("id")?.substringAfterLast('.')
                ?: content.optJSONObject("displayName")?.optStringOrNull("value") ?: continue
            typedIds.add(id)
            if (type.equals("trailer", true)) {
                // A page may include temporary playback URLs. Keep only metadata in the title cache.
                nodes[id] = trailerNode(id, video.optJSONObject("name")?.optStringOrNull("value"),
                    video.optJSONObject("thumbnail")?.optStringOrNull("url"), video.optJSONObject("runtime")?.optInt("value"))
            }
        }
        for (video in titles.asSequence().flatMap { jsonObjects(it.opt("trailer")) }) {
            if (video.optString("@type") != "VideoObject") continue
            val id = publicPageId(video.optString("embedUrl"), videoPagePath) ?: continue
            if (id in typedIds || id in nodes) continue
            val image = video.optJSONArray("thumbnailUrl")?.optString(0) ?: video.optStringOrNull("thumbnailUrl")
            val duration = try {
                Duration.parse(video.optString("duration")).seconds.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt()
            } catch (_: DateTimeParseException) { null }
            nodes[id] = trailerNode(id, video.optStringOrNull("name"), image, duration)
        }
        val edges = JSONArray()
        nodes.values.take(20).forEach { edges.put(JSONObject().put("node", it)) }
        return JSONObject().put("edges", edges)
    }

    private fun Document.matchingTitles(titleId: String): Sequence<JSONObject> =
        select("script[type=application/ld+json]").asSequence().flatMap { script ->
            val data = try { JSONTokener(script.data()).nextValue() } catch (_: JSONException) { null }
            jsonObjects(data).flatMap { root -> sequenceOf(root) + jsonObjects(root.opt("@graph")) }
        }.filter { title ->
            val url = title.optStringOrNull("url") ?: title.optString("@id")
            title.optString("@type") in titleTypes && publicPageId(url, titlePagePath) == titleId
        }

    private fun trailerNode(id: String, name: String?, image: String?, seconds: Int?): JSONObject = JSONObject()
        .put("id", id).put("contentType", JSONObject().put("id", "trailer"))
        .put("name", JSONObject().put("value", name)).put("thumbnail", JSONObject().put("url", image))
        .put("runtime", JSONObject().put("value", seconds))

    private fun jsonObjects(value: Any?): Sequence<JSONObject> = when (value) {
        is JSONObject -> sequenceOf(value)
        is JSONArray -> (0 until value.length()).asSequence().mapNotNull(value::optJSONObject)
        else -> emptySequence()
    }

    private fun publicPageId(value: String, path: Regex): String? {
        val url = imdbSite.resolve(value) ?: return null
        if (!url.isHttps || url.port() != 443 || url.host() !in setOf("www.imdb.com", "imdb.com") ||
            url.encodedUsername().isNotEmpty() || url.encodedPassword().isNotEmpty()) return null
        return path.matchEntire(url.encodedPath())?.groupValues?.get(1)
    }

    private fun Document.pageProps(): JSONObject? {
        val script = getElementById("__NEXT_DATA__") ?: return null
        return try {
            JSONObject(script.data()).optJSONObject("props")?.optJSONObject("pageProps")
        } catch (_: JSONException) { null }
    }

    internal fun videoPageSources(videoId: String, html: String): List<ImdbTrailerSource> {
        val doc = Jsoup.parse(html)
        val video = doc.pageProps()?.optJSONObject("videoPlaybackData")?.optJSONObject("video")
            ?: throw IOException("IMDb video metadata missing")
        val id = video.optStringOrNull("id") ?: doc.selectFirst("link[rel=canonical]")?.attr("href")
            ?.let { publicPageId(it, videoPagePath) }
        if (id != videoId) throw IOException("IMDb video identity mismatch")
        return parseSources(video)
    }

    private suspend fun readPage(kind: String, id: String): String {
        val request = Request.Builder().url(imdbSite.newBuilder().addPathSegment(kind).addPathSegment(id).addPathSegment("").build())
            .header("Accept", "text/html").header("User-Agent", "Koreplay/IMDbTrailers").build()
        val response = client.newCall(request).awaitTextResponse()
        if (response.code != 200 || response.body.isBlank()) {
            Log.w("ImdbTrailers", "IMDb $kind page returned HTTP ${response.code}")
            throw IOException("IMDb page HTTP ${response.code}")
        }
        return response.body
    }

    private suspend fun <T> withPublicPageFallback(query: suspend () -> T, page: suspend () -> T): T = try {
        query()
    } catch (_: IOException) {
        page()
    } catch (_: JSONException) {
        page()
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
