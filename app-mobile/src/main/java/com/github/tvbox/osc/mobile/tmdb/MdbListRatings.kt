package com.github.tvbox.osc.mobile.tmdb

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.ByteString.Companion.encodeUtf8
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

internal object MdbListRatings {
    private val scales = mapOf("imdb" to 10, "trakt" to 100, "tmdb" to 100, "letterboxd" to 5, "tomatoes" to 100, "popcorn" to 100)
    private val client by lazy {
        OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).followRedirects(false).build()
    }

    /** Recreated carousel pages can display a warm rating row before any coroutine is scheduled. */
    fun cachedAll(tmdbId: Int, isMovie: Boolean, apiKey: String): JSONArray? {
        if (apiKey.isBlank() || tmdbId <= 0) return null
        val endpoint = "/mdblist${path(tmdbId, isMovie)}"
        return TmdbResponseCache.peekBody(endpoint, allCacheKey(endpoint, apiKey))
            ?.let { runCatching { JSONArray(it) }.getOrNull() }
    }

    suspend fun load(tmdbId: Int, isMovie: Boolean, apiKey: String, fetch: (String, String) -> String = ::request): JSONArray {
        if (apiKey.isBlank() || tmdbId <= 0) return JSONArray()
        val all = loadAll(tmdbId, isMovie, apiKey, fetch)
        if (all.length() == 0) {
            // Older installations cached only the detail page's six sources.
            val legacyKey = "/mdblist${path(tmdbId, isMovie)}:${apiKey.encodeUtf8().sha256().hex()}"
            return withContext(Dispatchers.IO) {
                TmdbResponseCache.cachedBody(legacyKey)?.let { runCatching { JSONArray(it) }.getOrNull() } ?: JSONArray()
            }
        }
        val result = JSONArray()
        for ((source, max) in scales) {
            val item = (0 until all.length()).asSequence().map(all::getJSONObject)
                .firstOrNull { it.getString("source") == source } ?: continue
            if (!item.optBoolean("normalized") && item.getDouble("value") in 0.0..max.toDouble()) result.put(item)
        }
        return result
    }

    suspend fun loadAll(tmdbId: Int, isMovie: Boolean, apiKey: String, fetch: (String, String) -> String = ::request): JSONArray {
        if (apiKey.isBlank() || tmdbId <= 0) return JSONArray()
        val type = if (isMovie) "movie" else "show"
        val path = path(tmdbId, isMovie)
        val endpoint = "/mdblist$path"
        val cacheKey = allCacheKey(endpoint, apiKey)
        return withContext(Dispatchers.IO) {
            try {
                JSONArray(TmdbResponseCache.get(endpoint, cacheKey) {
                    val data = JSONObject(fetch(path, apiKey))
                    require(data.optJSONObject("ids")?.optInt("tmdb") == tmdbId && data.optString("type") == type)
                    val ratings = data.getJSONArray("ratings")
                    val items = JSONArray()
                    for (i in 0 until ratings.length()) {
                        val item = ratings.optJSONObject(i) ?: continue
                        val source = (item.opt("source") as? String)?.trim().orEmpty()
                        if (source.isEmpty()) continue
                        val value = item.optDouble("value").takeIf { it.isFinite() && it >= 0 }
                        val score = value ?: item.optDouble("score").takeIf { it in 0.0..100.0 } ?: continue
                        val votes = item.optLong("votes", -1)
                        items.put(JSONObject().put("source", source).put("value", score).apply {
                            if (value == null) put("normalized", true)
                            if (votes >= 0) put("votes", votes)
                        })
                    }
                    require(items.length() > 0)
                    items.toString()
                })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                JSONArray()
            }
        }
    }

    private fun path(id: Int, isMovie: Boolean) = "/tmdb/${if (isMovie) "movie" else "show"}/$id/"

    private fun allCacheKey(endpoint: String, apiKey: String) =
        "$endpoint:all-v1:${apiKey.encodeUtf8().sha256().hex()}"

    private fun request(path: String, apiKey: String): String {
        val url = HttpUrl.Builder().scheme("https").host("api.mdblist.com").encodedPath(path)
            .addQueryParameter("apikey", apiKey).build()
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("MDBList HTTP ${response.code()}")
            return response.body()?.string() ?: throw IOException("Missing MDBList response")
        }
    }
}
