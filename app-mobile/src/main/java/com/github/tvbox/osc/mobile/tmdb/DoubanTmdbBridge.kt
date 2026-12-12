package com.github.tvbox.osc.mobile.tmdb

import com.github.tvbox.osc.mobile.extension.MobileExtensions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

internal data class DoubanSubjectMatch(
    val id: String,
    val type: String,
    val title: String,
    val rating: Double?,
    val votes: Long?,
)

/**
 * TMDB ↔ 本地豆瓣引擎的共享数据桥：
 * - 为「TMDB 样式二」「TMDB 横屏详情」「百变 Emby 首页轮播」提供统一的豆瓣条目解析、豆瓣评分和豆瓣预告片兜底。
 * - 同一 (tmdbId, isMovie) 并发去重 + 持久缓存（走 TmdbResponseCache），预告片和评分只触发一次豆瓣检索。
 */
internal object DoubanTmdbBridge {

    private val memory = ConcurrentHashMap<String, Any>()
    private val inflight = ConcurrentHashMap<String, CompletableDeferred<DoubanSubjectMatch?>>()
    private val NO_MATCH = Any()

    private fun cacheEndpoint(tmdbId: Int, isMovie: Boolean): String =
        "/douban/match/${if (isMovie) "movie" else "tv"}/$tmdbId"

    private fun cacheKey(tmdbId: Int, isMovie: Boolean): String =
        "${cacheEndpoint(tmdbId, isMovie)}:v1"

    private fun toMatch(raw: String): DoubanSubjectMatch? = runCatching {
        val j = JSONObject(raw)
        if (!j.optBoolean("found", false)) return@runCatching null
        val id = j.optString("id").trim()
        if (id.isEmpty()) return@runCatching null
        DoubanSubjectMatch(
            id = id,
            type = j.optString("type").ifBlank { "tv" },
            title = j.optString("title"),
            rating = j.optDouble("rating", -1.0).takeIf { !it.isNaN() && it > 0.0 },
            votes = j.optLong("votes", -1L).takeIf { it > 0L },
        )
    }.getOrNull()

    private fun toJson(match: DoubanSubjectMatch?): String {
        val j = JSONObject().put("found", match != null)
        if (match != null) {
            j.put("id", match.id)
                .put("type", match.type)
                .put("title", match.title)
            if (match.rating != null && match.rating > 0.0) j.put("rating", match.rating)
            if (match.votes != null && match.votes > 0L) j.put("votes", match.votes)
        }
        return j.toString()
    }

    private fun matchToRatingJson(match: DoubanSubjectMatch?): JSONObject? {
        val value = match?.rating?.takeIf { it > 0.0 && it <= 10.0 } ?: return null
        return JSONObject()
            .put("source", "douban")
            .put("value", value)
            .apply { match.votes?.takeIf { it > 0L }?.let { put("votes", it) } }
    }

    /** 同步读取内存/磁盘缓存里的豆瓣评分，供百变 Emby 轮播首帧即时显示，零闪烁。 */
    fun cachedRatingItem(tmdbId: Int, isMovie: Boolean): JSONObject? {
        if (tmdbId < 0) {
            val seed = DoubanDetailFallbackStore.get(tmdbId) ?: return null
            val v = seed.rating?.takeIf { it > 0.0 && it <= 10.0 } ?: return null
            return JSONObject().put("source", "douban").put("value", v)
        }
        if (tmdbId == 0) return null
        val key = cacheKey(tmdbId, isMovie)
        val mem = memory[key]
        if (mem === NO_MATCH) return null
        if (mem is DoubanSubjectMatch) return matchToRatingJson(mem)
        val body = TmdbResponseCache.peekBody(cacheEndpoint(tmdbId, isMovie), key) ?: return null
        val parsed = toMatch(body)
        memory[key] = parsed ?: NO_MATCH
        return matchToRatingJson(parsed)
    }

    /** 解析 TMDB 条目（或负数合成的豆瓣兜底条目）对应的豆瓣 subject 信息（含评分与投票数）。 */
    suspend fun resolve(tmdbId: Int, isMovie: Boolean): DoubanSubjectMatch? {
        if (tmdbId == 0) return null
        if (tmdbId < 0) {
            return resolveFallbackSeed(tmdbId, isMovie)
        }
        val key = cacheKey(tmdbId, isMovie)
        memory[key]?.let { return if (it === NO_MATCH) null else it as DoubanSubjectMatch }
        // Missing optional metadata is not a failed match and must not be cached as one.
        if (MobileExtensions.registry.doubanDataSource == null) return null

        val existing = inflight[key]
        if (existing != null) return existing.await()

        val deferred = CompletableDeferred<DoubanSubjectMatch?>()
        val prev = inflight.putIfAbsent(key, deferred)
        if (prev != null) return prev.await()

        return try {
            val result = withContext(Dispatchers.IO) {
                val raw = TmdbResponseCache.get(cacheEndpoint(tmdbId, isMovie), key) {
                    val found = searchDoubanForTmdb(tmdbId, isMovie)
                    toJson(found)
                }
                toMatch(raw)
            }
            memory[key] = result ?: NO_MATCH
            deferred.complete(result)
            result
        } catch (e: CancellationException) {
            deferred.cancel(e)
            throw e
        } catch (_: Exception) {
            deferred.complete(null)
            null
        } finally {
            inflight.remove(key, deferred)
        }
    }

    private suspend fun resolveFallbackSeed(syntheticId: Int, isMovie: Boolean): DoubanSubjectMatch? {
        val seed = DoubanDetailFallbackStore.get(syntheticId) ?: return null
        val fallback = DoubanSubjectMatch(
            id = seed.doubanId,
            type = seed.type.ifBlank { if (isMovie) "movie" else "tv" },
            title = seed.title,
            rating = seed.rating?.takeIf { it > 0.0 },
            votes = null,
        )
        return withContext(Dispatchers.IO) {
            runCatching {
                val source = MobileExtensions.registry.doubanDataSource ?: return@withContext fallback
                val subj = source.subject(seed.doubanId, seed.type)
                val ratingObj = subj.optJSONObject("rating")
                val value = ratingObj?.optDouble("value", 0.0)?.takeIf { !it.isNaN() && it > 0.0 } ?: fallback.rating
                val count = ratingObj?.optLong("count", 0L)?.takeIf { it > 0L }
                fallback.copy(
                    type = subj.optString("type").ifBlank { fallback.type },
                    title = subj.optString("title").ifBlank { fallback.title },
                    rating = value,
                    votes = count,
                )
            }.getOrDefault(fallback)
        }
    }

    private suspend fun searchDoubanForTmdb(tmdbId: Int, isMovie: Boolean): DoubanSubjectMatch? {
        val (title, year) = runCatching {
            if (isMovie) {
                val d = TmdbApi.getMovieDetail(tmdbId)
                (d.title.orEmpty().trim()) to (d.releaseDate?.take(4).orEmpty())
            } else {
                val d = TmdbApi.getTvDetail(tmdbId)
                (d.name.orEmpty().trim()) to (d.firstAirDate?.take(4).orEmpty())
            }
        }.getOrNull() ?: return null
        if (title.isEmpty()) return null

        val source = MobileExtensions.registry.doubanDataSource ?: return null
        val searchJson = source.search(title, year.takeIf { it.length == 4 }, isMovie, limit = 5)
        val matched = searchJson.optJSONObject("matched") ?: return null
        val id = matched.optString("id").trim()
        if (id.isEmpty()) return null

        // 年份差异超过 2 年则拒绝（避免同名重拍或老剧误匹配）
        val targetY = year.toIntOrNull()
        val matchedY = matched.optString("year").take(4).toIntOrNull()
        if (targetY != null && matchedY != null && abs(targetY - matchedY) > 2) return null

        val ratingObj = matched.optJSONObject("rating")
        val value = ratingObj?.optDouble("value", 0.0)?.takeIf { !it.isNaN() && it > 0.0 }
        val count = ratingObj?.optLong("count", 0L)?.takeIf { it > 0L }
        return DoubanSubjectMatch(
            id = id,
            type = matched.optString("type").ifBlank { if (isMovie) "movie" else "tv" },
            title = matched.optString("title").ifBlank { title },
            rating = value,
            votes = count,
        )
    }

    /** 加载豆瓣评分 JSON 对象（{"source":"douban","value":8.5,"votes":12345}），无评分返回 null。 */
    suspend fun ratingItem(tmdbId: Int, isMovie: Boolean): JSONObject? =
        matchToRatingJson(resolve(tmdbId, isMovie))

    /** 将豆瓣评分合并到多平台评分数组首位（去重，不破坏原有 IMDb/Trakt/TMDB/烂番茄 等条目）。 */
    fun mergeWithDouban(
        mdbRatings: JSONArray,
        douban: JSONObject?,
        fallbackTmdbVote: Double? = null,
    ): JSONArray {
        val out = JSONArray()
        var hasDouban = false
        var hasTmdb = false
        if (douban != null) {
            out.put(douban)
            hasDouban = true
        }
        for (i in 0 until mdbRatings.length()) {
            val item = mdbRatings.optJSONObject(i) ?: continue
            val src = item.optString("source")
            if (src == "douban" && hasDouban) continue
            if (src == "tmdb") hasTmdb = true
            out.put(item)
        }
        // 当未配置 MDBList Key 但有豆瓣评分且本身是 TMDB 剧目时，顺手保留 TMDB 评分并排显示
        if (!hasTmdb && mdbRatings.length() == 0 && douban != null && fallbackTmdbVote != null && fallbackTmdbVote > 0.0) {
            val pct = kotlin.math.round(fallbackTmdbVote * 10.0).toInt().coerceIn(0, 100)
            out.put(JSONObject().put("source", "tmdb").put("value", pct))
        }
        return out
    }
}
