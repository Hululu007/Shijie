package com.github.tvbox.osc.mobile.ui.home.rfw

import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbImages
import com.github.tvbox.osc.mobile.tmdb.TmdbMatchOutcome
import com.github.tvbox.osc.mobile.tmdb.TmdbMatchResult
import com.github.tvbox.osc.mobile.tmdb.TmdbMatcher
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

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
) {
    /** 主视觉用图：优先横图，没有就退回竖版海报 */
    val hero: String get() = backdrop.ifBlank { poster }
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
        private val USAGE = Regex("""\.(tmdb|tmdbPoster|tmdbYear|titleLogo|backdrop)\b""")

        fun usedBy(source: String): Boolean = USAGE.containsMatchIn(source)
    }
}

/**
 * 轮播 TMDB 素材：先吃壳子的匹配记录和内存缓存，缺的才去查。
 * 每部最多三个请求（搜索 / 详情 / 图片），一次跑两条。
 */
object RfwTmdbArtStore {

    private val cache = HashMap<String, RfwTmdbArt>()

    fun cached(vod: VodItem, sourceKey: String?): RfwTmdbArt? =
        synchronized(cache) { cache[entry(vod.sourceKey.ifBlank { sourceKey }, vod.id)] }

    /** 按顺序两两补齐，每查到一部回调一次，主题不用等全部到齐 */
    suspend fun load(sourceKey: String?, vods: List<VodItem>, onOne: (VodItem, RfwTmdbArt) -> Unit) {
        val todo = vods.filter { it.id.isNotBlank() && cached(it, sourceKey) == null }
        todo.chunked(2).forEach { pair ->
            coroutineScope {
                pair.map { vod ->
                    async(Dispatchers.IO) {
                        vod to runCatching { resolve(vod.sourceKey.ifBlank { sourceKey }, vod) }.getOrNull()
                    }
                }.forEach { deferred ->
                    val (vod, art) = deferred.await()
                    if (art != null) {
                        synchronized(cache) { cache[entry(vod.sourceKey.ifBlank { sourceKey }, vod.id)] = art }
                        onOne(vod, art)
                    }
                }
            }
        }
    }

    fun clear() = synchronized(cache) { cache.clear() }

    private fun entry(sourceKey: String?, vodId: String) = "${sourceKey ?: "default"}:$vodId"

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
        return art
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
        return TmdbApi.getImageUrl(clean?.filePath ?: fallback, "w780")
    }

    private fun bestPoster(images: TmdbImages?, fallback: String?): String {
        val posters = images?.posters.orEmpty().filter { !it.filePath.isNullOrEmpty() }
        val pick = posters.firstOrNull { it.iso639_1?.trim()?.lowercase() == "zh" } ?: posters.firstOrNull()
        return TmdbApi.getImageUrl(pick?.filePath ?: fallback, "w500")
    }

    private fun bestLogo(images: TmdbImages?): String {
        val logos = images?.logos.orEmpty().filter { !it.filePath.isNullOrEmpty() }
        if (logos.isEmpty()) return ""
        val zh = logos.filter { it.iso639_1?.trim()?.lowercase() == "zh" }
        val pick = (zh.ifEmpty { logos }).maxByOrNull { (it.voteAverage ?: 0.0) * 10 + (it.width ?: 0) / 1000.0 }
        return TmdbApi.getImageUrl(pick?.filePath, "w500")
    }
}
