package com.github.tvbox.osc.mobile.ext.zhuiju.trakt

import org.json.JSONArray
import org.json.JSONObject

/**
 * 追更用到的 Trakt 接口，全部集中在这里：Trakt 改接口只改这一个文件。
 * 只取关系与进度（追了什么、什么时候播），剧名海报一律走 TMDB（中文、可代理、可缓存）。
 */
internal object TraktApi {

    suspend fun lastActivities(): JSONObject = TraktHttp.require("GET", "/sync/last_activities").json()

    /** 待看列表里的剧和电影（分页取全） */
    suspend fun watchlist(): List<TraktMedia> {
        val result = ArrayList<TraktMedia>()
        var page = 1
        while (true) {
            val response = TraktHttp.require("GET", "/sync/watchlist?page=$page&limit=250")
            response.array().objects().forEach { item ->
                val media = when (item.optString("type")) {
                    "show" -> TraktMedia.fromJson(item.optJSONObject("show"), isMovie = false)
                    "movie" -> TraktMedia.fromJson(item.optJSONObject("movie"), isMovie = true)
                    else -> null
                }
                media?.copy(listedAt = parseInstant(item.optString("listed_at")))?.let(result::add)
            }
            val pages = response.pageCount ?: 1
            if (page >= pages || page >= 20) break
            page += 1
        }
        return result
    }

    /** 我的日历（看过的剧 + 待看里的剧，已去掉隐藏的）。[startDate] 为 UTC yyyy-MM-dd，[days] ≤ 33 */
    suspend fun myCalendar(startDate: String, days: Int): List<TraktCalendarItem> =
        TraktHttp.require("GET", "/calendars/my/shows/$startDate/${days.coerceIn(1, 33)}").array().objects().mapNotNull { item ->
            val episode = item.optJSONObject("episode") ?: return@mapNotNull null
            val show = TraktMedia.fromJson(item.optJSONObject("show"), isMovie = false) ?: return@mapNotNull null
            val aired = parseInstant(item.optString("first_aired")) ?: return@mapNotNull null
            TraktCalendarItem(
                firstAired = aired,
                season = episode.optInt("season"),
                number = episode.optInt("number"),
                episodeTitle = episode.optString("title").takeIf { it.isNotBlank() && it != "null" },
                show = show,
            )
        }

    /** 加进待看；返回 Trakt 没认出来的条数 */
    suspend fun addToWatchlist(ids: TraktIds, isMovie: Boolean): Int =
        notFound(TraktHttp.require("POST", "/sync/watchlist", itemsBody(ids, isMovie)).json())

    suspend fun removeFromWatchlist(ids: TraktIds, isMovie: Boolean) {
        val response = TraktHttp.require("POST", "/sync/watchlist/remove", itemsBody(ids, isMovie)).json()
        // A 2xx response only means the request was accepted. Confirm the desired state before
        // allowing the caller to discard its durable outbox operation. This also catches proxies
        // or ID mismatches that return an empty/success response without changing the watchlist.
        val stillPresent = watchlist().any { item -> item.isMovie == isMovie && matches(item.ids, ids) }
        if (stillPresent && notFound(response) > 0) {
            throw TraktException(404, "Trakt 未能匹配目标内容，取消追更未确认；操作已保留待重试")
        }
        if (stillPresent)
            throw TraktException(
                409,
                "Trakt 待看列表仍包含这部内容，取消未确认；操作已保留待重试",
            )
    }

    /** 取消追更后，看过的剧也别再出现在「我的日历」里 */
    suspend fun hideFromCalendar(ids: TraktIds) {
        val response = TraktHttp.require("POST", "/users/hidden/calendar", itemsBody(ids, isMovie = false)).json()
        if (notFound(response) > 0) {
            throw TraktException(404, "Trakt 未能匹配目标内容，隐藏日历条目未确认；操作已保留待重试")
        }
    }

    /** 重新追更一部之前隐藏过的剧 */
    suspend fun unhideFromCalendar(ids: TraktIds) {
        TraktHttp.require("POST", "/users/hidden/calendar/remove", itemsBody(ids, isMovie = false))
    }

    /**
     * 一部剧的观看进度（不含特别篇）。[id] 为 Trakt id 或 slug（Trakt 的 /shows/{id} 不认 tmdb id）。
     * 返回 aired / completed / last_watched_at / seasons[].episodes[].completed / next_episode。
     */
    suspend fun showProgress(id: String): JSONObject {
        val response = TraktHttp.require("GET", "/shows/$id/progress/watched?hidden=false&specials=false&count_specials=false")
        val json = response.json()
        // Response.json() intentionally tolerates empty bodies for mutation endpoints. A malformed
        // progress response must not be interpreted as an empty watch history and erase local data.
        if (!json.has("seasons") || json.optJSONArray("seasons") == null) {
            throw TraktException(502, "Trakt 返回的观看进度格式无效，已保留现有进度并稍后重试")
        }
        return json
    }

    /**
     * 按名字搜剧 / 电影（公开接口，不用登录）。Trakt 会匹配中文译名和别名，「两京十五日」能直接搜到。
     * [isMovie] 为 null 时剧集和电影都搜。
     */
    suspend fun search(query: String, isMovie: Boolean?, limit: Int = 12): List<TraktMedia> {
        val type = when (isMovie) { true -> "movie"; false -> "show"; null -> "show,movie" }
        val q = java.net.URLEncoder.encode(query.trim(), "UTF-8")
        return TraktHttp.require("GET", "/search/$type?query=$q&limit=$limit", auth = false).array().objects().mapNotNull { item ->
            when (item.optString("type")) {
                "show" -> TraktMedia.fromJson(item.optJSONObject("show"), isMovie = false)
                "movie" -> TraktMedia.fromJson(item.optJSONObject("movie"), isMovie = true)
                else -> null
            }
        }
    }

    /** 用 tmdb id 查 Trakt 上的条目（拿到 trakt id / slug） */
    suspend fun lookupByTmdb(tmdb: Int, isMovie: Boolean, auth: Boolean = true): TraktIds? {
        val type = if (isMovie) "movie" else "show"
        // 搜索是公开接口：没登录 Trakt 也能查（只带 Client ID）
        return TraktHttp.require("GET", "/search/tmdb/$tmdb?type=$type", auth = auth).array().objects()
            .firstOrNull { it.optString("type") == type }
            ?.optJSONObject(type)?.optJSONObject("ids")
            ?.let { TraktIds.fromJson(it) }
            ?.takeIf { it.trakt != null || it.slug != null }
    }

    /** 标记看过；[watchedAt] 为本机标记的时间。返回 Trakt 没认出来的条数 */
    suspend fun addHistory(ids: TraktIds, season: Int, episodes: List<Int>, watchedAt: Long?): Int {
        val at = watchedAt?.let { java.time.Instant.ofEpochMilli(it).toString() }
        val body = episodesBody(ids, season, episodes) { episode -> at?.let { episode.put("watched_at", it) } }
        return notFound(TraktHttp.require("POST", "/sync/history", body).json())
    }

    /** 取消看过（删掉这几集的全部观看记录） */
    suspend fun removeHistory(ids: TraktIds, season: Int, episodes: List<Int>) {
        TraktHttp.require("POST", "/sync/history/remove", episodesBody(ids, season, episodes) {})
    }

    private fun episodesBody(ids: TraktIds, season: Int, episodes: List<Int>, decorate: (JSONObject) -> Unit): JSONObject {
        val list = JSONArray()
        episodes.distinct().sorted().forEach { number ->
            list.put(JSONObject().put("number", number).also(decorate))
        }
        val show = JSONObject()
            .put("ids", ids.toJson())
            .put("seasons", JSONArray().put(JSONObject().put("number", season).put("episodes", list)))
        return JSONObject().put("shows", JSONArray().put(show))
    }

    private fun itemsBody(ids: TraktIds, isMovie: Boolean): JSONObject =
        JSONObject().put(if (isMovie) "movies" else "shows", JSONArray().put(JSONObject().put("ids", ids.toJson())))

    private fun notFound(json: JSONObject): Int {
        val missing = json.optJSONObject("not_found") ?: return 0
        return (missing.optJSONArray("shows")?.length() ?: 0) + (missing.optJSONArray("movies")?.length() ?: 0) +
            (missing.optJSONArray("episodes")?.length() ?: 0) + (missing.optJSONArray("seasons")?.length() ?: 0)
    }

    private fun matches(actual: TraktIds, requested: TraktIds): Boolean =
        (requested.trakt != null && actual.trakt == requested.trakt) ||
            (requested.slug != null && actual.slug.equals(requested.slug, ignoreCase = true)) ||
            (requested.tmdb != null && actual.tmdb == requested.tmdb) ||
            (requested.imdb != null && actual.imdb.equals(requested.imdb, ignoreCase = true)) ||
            (requested.tvdb != null && actual.tvdb == requested.tvdb)
}
