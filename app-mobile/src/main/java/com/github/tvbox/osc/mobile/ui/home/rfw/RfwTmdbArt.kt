package com.github.tvbox.osc.mobile.ui.home.rfw

import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbImages
import com.github.tvbox.osc.mobile.tmdb.TmdbMatchOutcome
import com.github.tvbox.osc.mobile.tmdb.TmdbMatchResult
import com.github.tvbox.osc.mobile.tmdb.TmdbMatcher
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.base.App
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** 轮播用的 TMDB 素材；拿不到的字段是空串，图床地址已拼好，可以直接给 T4Image */
data class RfwTmdbArt(
    val isMovie: Boolean = true,
    val backdrop: String = "",
    val poster: String = "",
    val logo: String = "",
    val tagline: String = "",
    val overview: String = "",
    val genres: String = "",
    val year: String = "",
    val rating: String = "",
    val runtime: String = "",
    val tmdbId: Int? = null,
) {
    /** 主视觉用图：优先横图，没有就退回竖版海报 */
    val hero: String get() = backdrop.ifBlank { poster }
}

private val TMDB_IMAGE_SIZE_SEGMENT = Regex("^(?:w|h)[0-9]+/")

/** 只升级当前 TMDB 图床的尺寸段，保留代理前缀、图片路径和查询参数；站源图片不改。 */
internal fun rfwOriginalTmdbImage(url: String, imageBase: String): String {
    val base = imageBase.trimEnd('/')
    if (base.isEmpty() || !url.startsWith("$base/")) return url
    val path = url.substring(base.length + 1)
    val size = TMDB_IMAGE_SIZE_SEGMENT.find(path) ?: return url
    return "$base/original/" + path.substring(size.range.last + 1)
}

/** 旧素材缓存也即时使用清晰图，不必等待素材过期或重新刮削。 */
internal fun RfwTmdbArt.withOriginalImages(imageBase: String): RfwTmdbArt {
    val originalBackdrop = rfwOriginalTmdbImage(backdrop, imageBase)
    val originalPoster = rfwOriginalTmdbImage(poster, imageBase)
    return if (originalBackdrop == backdrop && originalPoster == poster) this
    else copy(backdrop = originalBackdrop, poster = originalPoster)
}

/** 壳子的三个 TMDB 条件，主题按它决定要不要换成 TMDB 素材 */
data class RfwTmdbFlags(
    val integration: Boolean = false,
    val autoScrape: Boolean = false,
    val configured: Boolean = false,
) {
    val enabled: Boolean get() = integration && autoScrape && configured

    companion object {
        fun read(): RfwTmdbFlags = RfwTmdbFlags(
            integration = TmdbStore.integrationEnabled,
            autoScrape = TmdbStore.autoScrapeEnabled,
            configured = TmdbApi.isConfigured,
        )

        /**
         * 主题源码里引用了 TMDB 字段（data.home.tmdb、item.tmdb / titleLogo / tmdbPoster / tmdbYear / backdrop）
         * 才算「支持 TMDB」：只有这类主题才去查素材、才把沉浸主视觉换成 TMDB 横图，
         * 没写这些字段的主题保持原样，也不白跑网络。第三方主题照着写就能获得同款能力。
         */
        private val USAGE = Regex("""\.(tmdb|tmdbId|tmdbPoster|tmdbYear|titleLogo|backdrop)\b""")

        fun usedBy(source: String): Boolean = USAGE.containsMatchIn(source)
    }
}

/**
 * 轮播 TMDB 素材：先吃壳子的匹配记录和本地缓存，缺的才去查。
 * 每部最多三个请求（搜索 / 详情 / 图片），一次跑两条；请求本身也走 TMDB 响应缓存。
 *
 * 查到的素材存进 kp_cache/tmdb_art.json：冷启动第一帧就能用上次的横图和标题 logo，
 * 不再先闪一下站源海报再换。过了保鲜期的照样先显示，后台再查一遍，有变化才回调。
 */
object RfwTmdbArtStore {

    private class Stored(val savedAt: Long, val art: RfwTmdbArt)

    private const val MAX_ENTRIES = 400
    private const val DAY = 24L * 60 * 60 * 1000

    private val cache = LinkedHashMap<String, Stored>(64, 0.75f, true)
    @Volatile private var loaded = false
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var saveJob: Job? = null

    /** 进首页前在后台读好，第一次组合时不用在主线程读文件 */
    fun prewarm() {
        if (!loaded) io.launch { ensureLoaded() }
    }

    fun cached(vod: VodItem, sourceKey: String?): RfwTmdbArt? {
        ensureLoaded()
        return synchronized(cache) { cache[entry(vod.sourceKey.ifBlank { sourceKey }, vod.id)]?.art }
            ?.withOriginalImages(TmdbApi.imageUrlBase)
    }

    /** 按顺序两两补齐，每查到一部回调一次，主题不用等全部到齐 */
    suspend fun load(sourceKey: String?, vods: List<VodItem>, onOne: (VodItem, RfwTmdbArt) -> Unit) {
        ensureLoaded()
        val freshMs = com.github.tvbox.osc.mobile.cache.CachePrefs.tmdbFreshDays * DAY
        val now = System.currentTimeMillis()
        val todo = vods.filter { vod ->
            if (vod.id.isBlank()) return@filter false
            val stored = synchronized(cache) { cache[entry(vod.sourceKey.ifBlank { sourceKey }, vod.id)] }
            stored?.art?.tmdbId == null || now - stored.savedAt !in 0 until freshMs
        }
        if (todo.isEmpty()) return
        todo.chunked(2).forEach { pair ->
            coroutineScope {
                pair.map { vod ->
                    async(Dispatchers.IO) {
                        vod to runCatching { resolve(vod.sourceKey.ifBlank { sourceKey }, vod) }.getOrNull()
                    }
                }.forEach { deferred ->
                    val (vod, art) = deferred.await()
                    if (art != null) {
                        val key = entry(vod.sourceKey.ifBlank { sourceKey }, vod.id)
                        val previous = synchronized(cache) {
                            cache.put(key, Stored(System.currentTimeMillis(), art))?.art
                        }
                        scheduleSave()
                        if (previous != art) onOne(vod, art)
                    }
                }
            }
        }
    }

    fun clear() {
        synchronized(cache) { cache.clear() }
        loaded = true
        saveJob?.cancel()
        runCatching { com.github.tvbox.osc.mobile.cache.KpCacheDirs.tmdbArt(App.getInstance()).delete() }
    }

    fun count(): Int {
        ensureLoaded()
        return synchronized(cache) { cache.size }
    }

    private fun entry(sourceKey: String?, vodId: String) = "${sourceKey ?: "default"}:$vodId"

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(cache) {
            if (loaded) return
            runCatching { readFile() }.onFailure { android.util.Log.w("RfwTmdbArt", "art cache unreadable", it) }
            loaded = true
        }
    }

    /** 素材里存的是完整图片地址；用户换了图片代理，就把旧前缀换成现在的 */
    private fun readFile() {
        val file = com.github.tvbox.osc.mobile.cache.KpCacheDirs.tmdbArt(App.getInstance())
        if (!file.isFile) return
        val root = JSONObject(file.readText())
        val oldBase = root.optString("base")
        val newBase = TmdbApi.imageUrlBase
        fun rebase(url: String) =
            if (oldBase.isNotEmpty() && oldBase != newBase && url.startsWith(oldBase)) newBase + url.substring(oldBase.length) else url
        val items = root.optJSONArray("items") ?: return
        val oldMatches by lazy { TmdbStore.allSavedMatches() }
        for (i in 0 until items.length()) {
            val o = items.optJSONObject(i) ?: continue
            val key = o.optString("k").takeIf { it.isNotEmpty() } ?: continue
            val art = RfwTmdbArt(
                isMovie = o.optBoolean("movie", true),
                tmdbId = o.optInt("tmdbId").takeIf { it > 0 } ?: oldMatches[key]?.takeIf { it.isMovie == o.optBoolean("movie", true) }?.tmdbId,
                backdrop = rebase(o.optString("backdrop")),
                poster = rebase(o.optString("poster")),
                logo = rebase(o.optString("logo")),
                tagline = o.optString("tagline"),
                overview = o.optString("overview"),
                genres = o.optString("genres"),
                year = o.optString("year"),
                rating = o.optString("rating"),
                runtime = o.optString("runtime"),
            ).withOriginalImages(newBase)
            cache[key] = Stored(o.optLong("at"), art)
        }
    }

    /** 一批素材查完再统一写一次 */
    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = io.launch {
            delay(1200)
            val items = JSONArray()
            synchronized(cache) {
                // 访问顺序：最久没用的在前，超出上限从前面丢
                val keep = cache.entries.toList().takeLast(MAX_ENTRIES)
                for ((key, stored) in keep) {
                    val a = stored.art
                    items.put(JSONObject()
                        .put("k", key).put("at", stored.savedAt).put("movie", a.isMovie).put("tmdbId", a.tmdbId)
                        .put("backdrop", a.backdrop).put("poster", a.poster).put("logo", a.logo)
                        .put("tagline", a.tagline).put("overview", a.overview).put("genres", a.genres)
                        .put("year", a.year).put("rating", a.rating).put("runtime", a.runtime))
                }
            }
            val json = JSONObject().put("v", 1).put("base", TmdbApi.imageUrlBase).put("items", items).toString()
            runCatching {
                val file = com.github.tvbox.osc.mobile.cache.KpCacheDirs.tmdbArt(App.getInstance())
                file.parentFile?.mkdirs()
                val temp = java.io.File(file.path + ".tmp")
                temp.writeText(json)
                if (!temp.renameTo(file)) { file.delete(); temp.renameTo(file) }
            }
        }
    }

    private suspend fun resolve(sourceKey: String?, vod: VodItem): RfwTmdbArt? {
        val saved = TmdbStore.getSavedMatch(sourceKey, vod.id)
        val match = if (saved != null) {
            TmdbMatchResult(saved.tmdbId, saved.title, saved.isMovie, 100.0, saved.posterPath, null, null)
        } else {
            val year = vod.year.takeIf { it > 0 }?.toString()
            (TmdbMatcher.matchOutcome(vod.name, year) as? TmdbMatchOutcome.Matched)?.result
        } ?: return null

        val art = if (match.isMovie) {
            val detail = runCatching { TmdbApi.getMovieDetail(match.id) }.getOrNull()
            val images = runCatching { TmdbApi.getMovieImages(match.id, allLanguages = true) }.getOrNull()
            build(
                isMovie = true,
                overview = detail?.overview,
                tagline = detail?.tagline,
                backdropPath = detail?.backdropPath,
                posterPath = detail?.posterPath ?: match.posterPath,
                year = detail?.releaseDate?.take(4) ?: vod.year.takeIf { it > 0 }?.toString(),
                rating = detail?.voteAverage,
                genres = detail?.genres?.map { it.name },
                runtime = detail?.runtime?.takeIf { it > 0 }?.let { "$it 分钟" },
                images = images,
            )
        } else {
            val detail = runCatching { TmdbApi.getTvDetail(match.id) }.getOrNull()
            val images = runCatching { TmdbApi.getTvImages(match.id, allLanguages = true) }.getOrNull()
            val episodes = detail?.numberOfEpisodes ?: 0
            val seasons = detail?.numberOfSeasons ?: 0
            build(
                isMovie = false,
                overview = detail?.overview,
                tagline = detail?.tagline,
                backdropPath = detail?.backdropPath,
                posterPath = detail?.posterPath ?: match.posterPath,
                year = detail?.firstAirDate?.take(4) ?: vod.year.takeIf { it > 0 }?.toString(),
                rating = detail?.voteAverage,
                genres = detail?.genres?.map { it.name },
                runtime = when {
                    episodes > 0 -> "全 $episodes 集"
                    seasons > 0 -> "$seasons 季"
                    else -> null
                },
                images = images,
            )
        }

        // 查到了就记一笔，下次轮播和详情页都不用再搜
        if (saved == null) {
            TmdbStore.saveMatch(sourceKey, vod.id, TmdbStore.SavedMatch(match.id, match.isMovie, match.title, match.posterPath, null))
        }
        return art.copy(tmdbId = match.id)
    }

    private fun build(
        isMovie: Boolean,
        overview: String?,
        tagline: String?,
        backdropPath: String?,
        posterPath: String?,
        year: String?,
        rating: Double?,
        genres: List<String>?,
        runtime: String?,
        images: TmdbImages?,
    ) = RfwTmdbArt(
        isMovie = isMovie,
        backdrop = bestBackdrop(images, backdropPath),
        poster = bestPoster(images, posterPath),
        logo = bestLogo(images),
        tagline = tagline.orEmpty().trim(),
        overview = overview.orEmpty().trim(),
        genres = genres.orEmpty().take(2).joinToString(" / "),
        year = year.orEmpty(),
        rating = rating?.takeIf { it > 0 }?.let { "%.1f".format(java.util.Locale.US, it) }.orEmpty(),
        runtime = runtime.orEmpty(),
    )

    /** 无字剧照优先，其次详情里的背景图 */
    private fun bestBackdrop(images: TmdbImages?, fallback: String?): String {
        val clean = images?.backdrops.orEmpty()
            .filter { it.iso639_1.isNullOrBlank() && !it.filePath.isNullOrEmpty() }
            .maxByOrNull { (it.voteAverage ?: 0.0) * 100 + (it.width ?: 0) / 1000.0 }
        return TmdbApi.getImageUrl(clean?.filePath ?: fallback, "original")
    }

    private fun bestPoster(images: TmdbImages?, fallback: String?): String {
        val posters = images?.posters.orEmpty().filter { !it.filePath.isNullOrEmpty() }
        val pick = posters.firstOrNull { it.iso639_1?.trim()?.lowercase() == "zh" } ?: posters.firstOrNull()
        return TmdbApi.getImageUrl(pick?.filePath ?: fallback, "original")
    }

    private fun bestLogo(images: TmdbImages?): String {
        val logos = images?.logos.orEmpty().filter { !it.filePath.isNullOrEmpty() }
        if (logos.isEmpty()) return ""
        val zh = logos.filter { it.iso639_1?.trim()?.lowercase() == "zh" }
        val pick = (zh.ifEmpty { logos }).maxByOrNull { (it.voteAverage ?: 0.0) * 10 + (it.width ?: 0) / 1000.0 }
        return TmdbApi.getImageUrl(pick?.filePath, "w500")
    }
}
