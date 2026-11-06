package com.github.tvbox.osc.mobile.ext.zhuiju.recommend

import android.util.Log
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbItem
import com.github.tvbox.osc.mobile.ext.zhuiju.settings.ServiceConfig
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** 豆瓣热播榜条目（PeekPro DoubanHotItem） */
data class DoubanHotItem(
    val id: String = "",
    val type: String = "",
    val title: String = "",
    val year: String = "",
    val poster: String = "",
    val rating: Double = 0.0,
    val cardSubtitle: String = "",
    val episodesInfo: String = "",
    val imdbId: String = "",
    val originalTitle: String = "",
    val aka: List<String> = emptyList(),
    val tmdb: DoubanHotTmdb? = null,
) {
    val isMovie: Boolean get() = type == "movie"

    /** 类型 + 集数，和豆瓣卡片副标题保持一致 */
    val subtitle: String
        get() = listOf(cardSubtitle, episodesInfo).filter { it.isNotEmpty() }.joinToString(" · ")

    companion object {
        fun fromJson(json: JSONObject): DoubanHotItem {
            val tmdbJson = json.optJSONObject("tmdb")
            return DoubanHotItem(
                id = json.optString("id"),
                type = json.optString("type"),
                title = json.optString("title").trim(),
                year = json.optString("year").trim(),
                poster = json.optString("poster"),
                rating = json.optJSONObject("rating")?.optDouble("value") ?: 0.0,
                cardSubtitle = json.optString("cardSubtitle"),
                episodesInfo = json.optString("episodesInfo"),
                imdbId = json.optString("imdbId").trim(),
                originalTitle = json.optString("originalTitle").trim(),
                aka = json.optJSONArray("aka")?.let { arr -> (0 until arr.length()).map { arr.optString(it) } }.orEmpty(),
                tmdb = tmdbJson?.let(DoubanHotTmdb::fromJson),
            )
        }
    }
}

/** 服务端映射好的 TMDB 信息（只回路径，客户端用自己的图片代理拼） */
data class DoubanHotTmdb(
    val id: Int = 0,
    val type: String = "tv",
    val title: String = "",
    val year: String = "",
    val posterPath: String = "",
    val backdropPath: String = "",
    val logoPath: String = "",
    val thumbnailPath: String = "",
    val rating: Double = 0.0,
    val overview: String = "",
) {
    val isMovie: Boolean get() = type == "movie"

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("type", type)
        .put("title", title)
        .put("year", year)
        .put("posterPath", posterPath)
        .put("backdropPath", backdropPath)
        .put("logoPath", logoPath)
        .put("thumbnailPath", thumbnailPath)
        .put("rating", rating)
        .put("overview", overview)

    companion object {
        fun fromJson(json: JSONObject) = DoubanHotTmdb(
            id = json.optInt("id", 0),
            type = json.optString("type").ifEmpty { "tv" },
            title = json.optString("title"),
            year = json.optString("year"),
            posterPath = json.optString("posterPath"),
            backdropPath = json.optString("backdropPath"),
            logoPath = json.optString("logoPath"),
            thumbnailPath = json.optString("thumbnailPath"),
            rating = json.optDouble("rating", 0.0),
            overview = json.optString("overview"),
        )
    }
}

/** 热播榜分页结果 */
data class DoubanHotPage(
    val collection: String = "",
    val label: String = "",
    val items: List<DoubanHotItem> = emptyList(),
    val total: Int = 0,
    val hasMore: Boolean = false,
    val start: Int = 0,
) {
    companion object {
        fun fromJson(json: JSONObject) = DoubanHotPage(
            collection = json.optString("collection"),
            label = json.optString("label"),
            items = json.optJSONArray("items")
                ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(DoubanHotItem::fromJson) } }
                .orEmpty(),
            total = json.optInt("total", 0),
            hasMore = json.optBoolean("hasMore", false),
            start = json.optInt("start", 0),
        )
    }
}

/** 推荐条目：豆瓣热播榜映射后的统一模型（PeekPro RecommendItem 的移动端裁剪版） */
data class RecommendItem(
    val id: String,
    val tmdbId: Int? = null,
    val type: String = "tv",
    val mediaType: String = "douban",
    val title: String,
    val year: String? = null,
    val posterPath: String,
    val backdropPath: String,
    val rating: Double? = null,
    val genreTitle: String? = null,
    val subTitle: String? = null,
    val episodesInfo: String? = null,
    val description: String? = null,
    val originalName: String? = null,
    val logoPath: String? = null,
    val thumbnailPath: String? = null,
) {
    val isMovie: Boolean get() = type == "movie"

    /** TMDB 路径拼全尺寸图；豆瓣直链原样返回 */
    val fullPosterPath: String
        get() = if (posterPath.startsWith("http")) posterPath else TmdbApi.getImageUrl(posterPath, "w780")

    val fullBackdropPath: String
        get() = if (backdropPath.startsWith("http")) backdropPath else TmdbApi.getImageUrl(backdropPath, "w1280")

    val fullLogoPath: String
        get() = logoPath?.let { if (it.startsWith("http")) it else TmdbApi.getImageUrl(it, "original") }.orEmpty()
}

/** 豆瓣热播榜分区定义 */
data class DoubanHotSectionDef(
    val collection: String,
    val title: String,
    val subTitle: String,
    val color: Long,
)

/** 豆瓣热播榜，走高级配置里的豆瓣剧评服务（PeekPro DoubanHotApi 的 /hot 接口） */
object DoubanHotApi {

    private const val TAG = "DoubanHot"
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    const val tvHot = "tv_hot"
    const val domestic = "tv_domestic"
    const val american = "tv_american"
    const val japanese = "tv_japanese"
    const val korean = "tv_korean"
    const val animation = "tv_animation"
    const val documentary = "tv_documentary"
    const val movieHot = "movie_hot"

    /** 首页分区（轮播取热播剧集前六，其余分区各自一榜） */
    val sectionDefs = listOf(
        DoubanHotSectionDef(domestic, "国产剧", "豆瓣近期热门国产剧", 0xFF2979FF),
        DoubanHotSectionDef(american, "欧美剧", "豆瓣近期热门美剧", 0xFF7C4DFF),
        DoubanHotSectionDef(japanese, "日剧", "豆瓣近期热门日剧", 0xFFFF7043),
        DoubanHotSectionDef(korean, "韩剧", "豆瓣近期热门韩剧", 0xFFEC407A),
        DoubanHotSectionDef(animation, "动画", "豆瓣近期热门动画", 0xFF26C6DA),
        DoubanHotSectionDef(documentary, "纪录片", "豆瓣近期热门纪录片", 0xFF66BB6A),
        DoubanHotSectionDef(movieHot, "热播电影", "豆瓣新片榜", 0xFFFFD700),
    )

    val available: Boolean get() = ServiceConfig.doubanReviewAvailable

    private fun endpoint(path: String, query: Map<String, String>): String {
        val merged = query + mapOf("proxy" to "1")
        val queryPart = merged.entries.joinToString("&") { (k, v) ->
            "${java.net.URLEncoder.encode(k, "UTF-8")}=${java.net.URLEncoder.encode(v, "UTF-8")}"
        }
        val base = ServiceConfig.doubanReviewBase
        return if (base.contains('?')) "${base.trimEnd('/')}&$queryPart" else "${base.trimEnd('/')}$path?$queryPart"
    }

    /** 取热播榜；map=1 让服务端顺便映射 TMDB，logo=N 让轮播条目带文字 logo */
    suspend fun fetch(
        collection: String,
        start: Int = 0,
        count: Int = 18,
        logoCount: Int = 0,
    ): DoubanHotPage? = withContext(Dispatchers.IO) {
        if (!available || collection.isEmpty()) return@withContext null
        try {
            val url = endpoint(
                "/hot",
                buildMap {
                    put("collection", collection)
                    put("start", "$start")
                    put("count", "$count")
                    put("imdb", "1")
                    put("map", "1")
                    if (logoCount > 0) put("logo", "$logoCount")
                },
            )
            val request = Request.Builder().url(url).get().build()
            client.newCall(request).execute().use { response ->
                val body = response.body()?.string().orEmpty()
                if (!response.isSuccessful) {
                    Log.w(TAG, "$collection 返回异常: HTTP ${response.code()}")
                    return@use null
                }
                val data = JSONObject(body)
                if (data.optBoolean("ok", false)) DoubanHotPage.fromJson(data) else null
            }
        } catch (e: Exception) {
            Log.w(TAG, "$collection 请求失败: ${e.message}")
            null
        }
    }
}

/** 豆瓣热播条目 → 推荐项（PeekPro DoubanHotMapper：服务端映射优先，客户端 IMDb/标题搜索兜底） */
object DoubanHotMapper {

    private const val TAG = "DoubanHot"

    /** [withLogo] 只在轮播用，每张 logo 都要单独请求 TMDB images */
    suspend fun map(item: DoubanHotItem, withLogo: Boolean = false): RecommendItem {
        val server = item.tmdb ?: DoubanHotMapCache.get(item.id)
        if (server != null && server.id > 0) {
            return fromTmdb(item, ensureLogo(item, server, withLogo))
        }

        val fallback = fromDouban(item)
        if (item.title.isEmpty() || !TmdbApi.isConfigured) return fallback

        val hit = matchTmdb(item) ?: return fallback
        val mapped = DoubanHotTmdb(
            id = hit.id,
            type = if (item.isMovie) "movie" else "tv",
            title = hit.displayTitle,
            year = hit.date?.takeIf { it.length >= 4 }?.substring(0, 4) ?: item.year,
            posterPath = hit.posterPath.orEmpty(),
            backdropPath = hit.backdropPath.orEmpty(),
            rating = hit.voteAverage ?: 0.0,
            overview = hit.overview.orEmpty(),
        )
        val withImages = ensureLogo(item, mapped, withLogo)
        DoubanHotMapCache.put(item.id, withImages)
        return fromTmdb(item, withImages)
    }

    /** 整榜并发映射（6 并发），单条失败降级成豆瓣图，不拖垮整榜 */
    suspend fun mapAll(items: List<DoubanHotItem>, withLogo: Boolean = false, concurrency: Int = 6): List<RecommendItem> =
        kotlinx.coroutines.coroutineScope {
            val result = arrayOfNulls<RecommendItem>(items.size)
            val cursor = java.util.concurrent.atomic.AtomicInteger(0)
            repeat(minOf(items.size, concurrency)) {
                launch(Dispatchers.IO) {
                    while (true) {
                        val index = cursor.getAndIncrement()
                        if (index >= items.size) break
                        result[index] = try {
                            map(items[index], withLogo)
                        } catch (e: Exception) {
                            fromDouban(items[index])
                        }
                    }
                }
            }
            // coroutineScope 等全部 worker 结束后才返回
            result.mapIndexed { i, r -> r ?: fromDouban(items[i]) }
        }

    /** 需要 logo 时补一次 images 请求（服务端没配 token 或没取到 logo 的情况） */
    private suspend fun ensureLogo(item: DoubanHotItem, tmdb: DoubanHotTmdb, withLogo: Boolean): DoubanHotTmdb {
        if (!withLogo || tmdb.logoPath.isNotEmpty()) return tmdb
        val images = imagesOf(
            tmdb.id,
            isMovie = item.isMovie || tmdb.isMovie,
            mainPaths = listOf(tmdb.backdropPath, tmdb.posterPath, item.poster),
        ) ?: return tmdb
        return tmdb.copy(logoPath = images.first, thumbnailPath = tmdb.thumbnailPath.ifEmpty { images.second })
    }

    private suspend fun matchTmdb(item: DoubanHotItem): TmdbItem? {
        if (item.imdbId.isNotEmpty()) {
            try {
                TmdbApi.findByImdb(item.imdbId, item.isMovie)?.let { return it }
            } catch (e: Exception) {
                Log.w(TAG, "IMDb 反查失败 ${item.imdbId}: ${e.message}")
            }
        }
        // 中文名搜不到时，用原名/又名里的英文名再试（综艺基本只有这条路）
        for (keyword in searchKeywords(item)) {
            val hit = searchByTitle(keyword, item)
            if (hit != null) return hit
        }
        return null
    }

    /** 搜索关键词：中文名 → 原名 → 又名（去掉「(港)」这类后缀，最多三个） */
    private fun searchKeywords(item: DoubanHotItem): List<String> {
        fun clean(value: String) = value
            .replace(Regex("""[（(][^）)]*[）)]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        val keywords = mutableListOf<String>()
        fun add(value: String) {
            val text = clean(value)
            if (text.isEmpty() || text.length > 60) return
            if (keywords.any { it.lowercase() == text.lowercase() }) return
            keywords.add(text)
        }
        add(item.title)
        add(item.originalTitle)
        for (name in item.aka) {
            if (keywords.size >= 3) break
            add(name)
        }
        return keywords
    }

    private suspend fun searchByTitle(keyword: String, item: DoubanHotItem): TmdbItem? = try {
        val response = if (item.isMovie) TmdbApi.searchMovie(keyword) else TmdbApi.searchTv(keyword)
        if (response.results.isEmpty()) null else pickBest(response.results, item)
    } catch (e: Exception) {
        null
    }

    /** 年份差越小越优先，其次评分高的 */
    private fun pickBest(results: List<TmdbItem>, item: DoubanHotItem): TmdbItem? {
        val targetYear = item.year.toIntOrNull()
        var best: TmdbItem? = null
        var bestScore = Double.NEGATIVE_INFINITY
        for (result in results) {
            var score = (result.voteAverage ?: 0.0) / 10
            val date = result.date.orEmpty()
            val hitYear = if (date.length >= 4) date.substring(0, 4).toIntOrNull() else null
            if (targetYear != null && hitYear != null) {
                val diff = Math.abs(targetYear - hitYear)
                score += when {
                    diff == 0 -> 5.0
                    diff == 1 -> 2.0
                    else -> -diff.toDouble()
                }
            }
            if (score > bestScore) {
                bestScore = score
                best = result
            }
        }
        return best
    }

    /** 返回 (logoPath, thumbnailPath)：中文 logo 优先；缩略图优先挑和主图不同的一张 */
    private suspend fun imagesOf(tmdbId: Int, isMovie: Boolean, mainPaths: List<String>): Pair<String, String>? = try {
        val images = if (isMovie) TmdbApi.getMovieImages(tmdbId) else TmdbApi.getTvImages(tmdbId)
        val logo = images.logos
            .sortedByDescending { image ->
                val language = image.iso639_1?.lowercase().orEmpty()
                (image.voteAverage ?: 0.0) + when (language) {
                    "zh", "zh-cn" -> 100.0
                    "en" -> 50.0
                    "" -> 10.0
                    else -> 0.0
                }
            }
            .firstOrNull()
        val candidates = (images.backdrops.mapNotNull { it.filePath } + images.posters.mapNotNull { it.filePath })
            .filter { it.isNotEmpty() }
        val distinct = candidates.firstOrNull { it !in mainPaths } ?: candidates.firstOrNull().orEmpty()
        Pair(logo?.filePath.orEmpty(), distinct)
    } catch (e: Exception) {
        Log.w(TAG, "images 获取失败 $tmdbId: ${e.message}")
        null
    }

    /** 有 TMDB 数据就用它的海报/logo，标题仍用豆瓣中文名 */
    private fun fromTmdb(item: DoubanHotItem, tmdb: DoubanHotTmdb): RecommendItem = RecommendItem(
        id = "tmdb_${tmdb.id}",
        tmdbId = tmdb.id,
        type = if (item.isMovie) "movie" else "tv",
        mediaType = "tmdb",
        title = item.title.ifEmpty { tmdb.title },
        year = tmdb.year.ifEmpty { item.year },
        posterPath = tmdb.posterPath.ifEmpty { item.poster },
        backdropPath = tmdb.backdropPath.ifEmpty { item.poster },
        rating = when {
            tmdb.rating > 0 -> tmdb.rating
            item.rating > 0 -> item.rating
            else -> null
        },
        genreTitle = item.subtitle.ifEmpty { tmdb.year },
        subTitle = item.cardSubtitle,
        episodesInfo = item.episodesInfo.ifEmpty { null },
        description = tmdb.overview,
        originalName = item.originalTitle.ifEmpty { null },
        logoPath = tmdb.logoPath.ifEmpty { null },
        thumbnailPath = tmdb.thumbnailPath.ifEmpty { null },
    )

    /** 没匹配到 TMDB 也要能显示：用豆瓣的海报和评分 */
    private fun fromDouban(item: DoubanHotItem): RecommendItem = RecommendItem(
        id = "douban_${item.id}",
        type = if (item.isMovie) "movie" else "tv",
        mediaType = "douban",
        title = item.title,
        year = item.year,
        posterPath = item.poster,
        backdropPath = item.poster,
        rating = item.rating.takeIf { it > 0 },
        genreTitle = item.subtitle.ifEmpty { item.year },
        subTitle = item.cardSubtitle,
        episodesInfo = item.episodesInfo.ifEmpty { null },
        originalName = item.originalTitle.ifEmpty { null },
    )
}

/** 客户端映射结果缓存，键是豆瓣 id（PeekPro DoubanHotMapCache，最多 400 条） */
object DoubanHotMapCache {

    private const val TAG = "DoubanHot"

    private const val STORAGE_KEY = "douban_hot_tmdb_map"
    private const val MAX_ENTRIES = 400

    private fun readAll(): MutableMap<String, JSONObject> = try {
        val obj = JSONObject(Hawk.get(STORAGE_KEY, "{}"))
        val map = mutableMapOf<String, JSONObject>()
        obj.keys().forEach { key -> obj.optJSONObject(key)?.let { map[key] = it } }
        map
    } catch (e: Exception) {
        mutableMapOf()
    }

    fun get(doubanId: String): DoubanHotTmdb? {
        if (doubanId.isEmpty()) return null
        val raw = readAll()[doubanId] ?: return null
        return runCatching { DoubanHotTmdb.fromJson(raw) }.getOrNull()
    }

    fun put(doubanId: String, tmdb: DoubanHotTmdb) {
        putAll(mapOf(doubanId to tmdb))
    }

    fun putAll(entries: Map<String, DoubanHotTmdb>) {
        if (entries.isEmpty()) return
        val all = readAll()
        all.putAll(entries.mapValues { it.value.toJson() })
        if (all.size > MAX_ENTRIES) {
            val keep = all.keys.drop(all.size - MAX_ENTRIES)
            all.keys.retainAll { it in keep.toSet() }
        }
        val obj = JSONObject()
        all.forEach { (key, value) -> obj.put(key, value) }
        Hawk.put(STORAGE_KEY, obj.toString())
    }
}
