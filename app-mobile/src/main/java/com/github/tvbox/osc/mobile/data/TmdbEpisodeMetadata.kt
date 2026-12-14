package com.github.tvbox.osc.mobile.data

import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbEpisodeDetail
import com.github.tvbox.osc.mobile.tmdb.TmdbSeasonDetail
import com.github.tvbox.osc.mobile.tmdb.TmdbSeasonSummary
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/** Align the current line each time it is opened. TmdbApi caches the raw TV and season responses. */
internal suspend fun loadEpisodeMetadata(tvId: Int, source: PlaySource, vodName: String): List<EpisodeMeta?> = withContext(Dispatchers.IO) {
    if (tvId <= 0 || source.episodes.isEmpty() || !TmdbApi.isConfigured) return@withContext emptyList()
    val seasons = TmdbApi.getTvDetail(tvId).seasons.filter { (it.episodeCount ?: 0) > 0 }.sortedBy { it.seasonNumber }
    if (seasons.isEmpty()) return@withContext emptyList()
    val coordinates = sourceEpisodeCoordinates(seasons, source, vodName, TmdbStore.selectedSeasonFor(tvId))
    val available = seasons.map { it.seasonNumber }.toSet()
    val bySeason = coordinates.mapNotNull { it?.season }.distinct().filter { it in available }.associateWith { season ->
        try {
            TmdbApi.getTvSeasonDetail(tvId, season).episodes.associateBy { it.episodeNumber }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            android.util.Log.w("DetailVM", "TMDB season $season unavailable for TV $tvId", error)
            emptyMap()
        }
    }
    coordinates.map { coordinate ->
        coordinate ?: return@map null
        val (season, number) = coordinate
        if (number == null) return@map null
        bySeason[season]?.get(number)?.toMetadata(season, number)
    }.takeIf { items -> items.any { it != null } }.orEmpty()
}

private fun TmdbEpisodeDetail.toMetadata(season: Int, number: Int) = EpisodeMeta(
    seasonNumber = season, episodeNumber = number, name = name, overview = overview,
    stillPath = stillPath, runtime = runtime, voteAverage = voteAverage, airDate = airDate,
)

internal data class EpisodeCoordinate(val season: Int, val number: Int?, val titleToMatch: String? = null)

/** A source index stays attached to its original season/episode even on reversed or incomplete lines. */
internal fun sourceEpisodeCoordinates(
    seasons: List<TmdbSeasonSummary>, source: PlaySource, vodName: String, preferred: Int?,
    allowPositionFallback: Boolean = true,
): List<EpisodeCoordinate?> {
    val regular = seasons.filter { it.seasonNumber > 0 }
    val lineSeason = EpisodeNumber.season(source.flag) ?: EpisodeNumber.season(vodName)
    val exact = regular.filter { it.episodeCount == source.episodes.size }
    val completeSeries = regular.size > 1 && regular.sumOf { it.episodeCount ?: 0 } == source.episodes.size
    val inferred = when {
        regular.size == 1 -> regular.single().seasonNumber
        exact.size == 1 -> exact.single().seasonNumber
        !completeSeries && exact.ifEmpty { regular }.any { it.seasonNumber == preferred } -> preferred
        else -> null
    }
    // For a continuous multi-season listing, a global episode number resolves to a season/local number.
    val ordered = if (completeSeries) regular.flatMap { season ->
        (1..(season.episodeCount ?: 0)).map { EpisodeCoordinate(season.seasonNumber, it) }
    } else emptyList()
    val numbers = source.episodes.map { EpisodeNumber.parse(it.name) }
    val continuous = completeSeries && numbers.toSet() == (1..ordered.size).toSet()
    return source.episodes.mapIndexed { index, episode ->
        val n = numbers[index]
        val season = EpisodeNumber.season(episode.name) ?: lineSeason ?: inferred
        when {
            season != null -> EpisodeCoordinate(season, n ?: (index + 1).takeIf { allowPositionFallback }, episode.name)
            continuous && n != null -> ordered[n - 1]
            allowPositionFallback -> ordered.getOrNull(index)?.takeIf { n == null || n == it.number }
            else -> null
        }
    }
}

/** TMDB episode number -> playable source index. An ambiguous target cannot start playback. */
internal fun previewEpisodeIndices(
    seasons: List<TmdbSeasonSummary>, source: PlaySource, vodName: String, preview: TmdbSeasonDetail,
): Map<Int, Int> {
    val coordinates = inlineCoordinates(seasons, source, vodName)
    return matchedSeasonEpisodes(source, coordinates, preview).associate { it.number to it.sourceIndex }
}

private fun inlineCoordinates(seasons: List<TmdbSeasonSummary>, source: PlaySource, vodName: String) =
    sourceEpisodeCoordinates(seasons.filter { (it.episodeCount ?: 0) > 0 }.sortedBy { it.seasonNumber },
        source, vodName, preferred = null, allowPositionFallback = false)

private data class MatchedEpisode(val sourceIndex: Int, val number: Int, val detail: TmdbEpisodeDetail)

/** Both the preview and the player menu use the same one-to-one matches, in the original source order. */
private fun matchedSeasonEpisodes(
    source: PlaySource, coordinates: List<EpisodeCoordinate?>, season: TmdbSeasonDetail,
): List<MatchedEpisode> {
    val episodes = season.episodes.filter { it.episodeNumber != null && (it.seasonNumber == null || it.seasonNumber == season.seasonNumber) }
    val byTitle = episodes.groupBy { it.name?.trim() }
    val byNumber = episodes.groupBy { it.episodeNumber }
    return coordinates.mapIndexedNotNull { index, coordinate ->
        if (coordinate == null || coordinate.season != season.seasonNumber || source.episodes[index].url.isBlank()) return@mapIndexedNotNull null
        val name = coordinate.titleToMatch?.trim()
        val titleMatch = if (name.isNullOrEmpty()) null else byTitle[name]?.singleOrNull()
        val number = titleMatch?.episodeNumber ?: coordinate.number ?: return@mapIndexedNotNull null
        byNumber[number]?.singleOrNull()?.let { MatchedEpisode(index, number, it) }
    }.groupBy { it.number }.values.mapNotNull { it.singleOrNull() }
}

/** Publish the featured season immediately, then fill in other seasons represented by the active line. */
internal fun inlinePlayerEpisodeMetadata(
    tvId: Int, seasons: List<TmdbSeasonSummary>, source: PlaySource, vodName: String, featured: TmdbSeasonDetail?,
) = flow {
    val coordinates = inlineCoordinates(seasons, source, vodName)
    val available = seasons.map { it.seasonNumber }.toSet()
    val needed = coordinates.mapNotNull { it?.season }.distinct().filter { it in available }
        .sortedBy { it != featured?.seasonNumber }
    val metadata = MutableList<EpisodeMeta?>(source.episodes.size) { null }
    for (number in needed) {
        val season = if (featured?.seasonNumber == number) featured else try {
            TmdbApi.getTvSeasonDetail(tvId, number)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            android.util.Log.w("TmdbInline", "Episode menu could not load season $number for TV $tvId", error)
            continue
        }
        val matches = matchedSeasonEpisodes(source, coordinates, season)
        if (matches.isEmpty()) continue
        for (match in matches) metadata[match.sourceIndex] = match.detail.toMetadata(number, match.number)
        emit(metadata.toList())
    }
}.flowOn(Dispatchers.IO)

private val placeholder = Regex("""(?i)(?:(?:Episode|Ep\.?|E)\s*\d+|第\s*[0-9零〇一二三四五六七八九十百千两]+\s*[集话話期])""")

private fun EpisodeMeta.subtitle(): String? {
    val raw = name?.trim() ?: return null
    val title = bracketedEpisodeName(raw)?.takeIf { it.first == episodeNumber }?.second ?: raw
    return title.takeUnless { it.isEmpty() || it == "null" || placeholder.matches(it) }
}

internal fun List<EpisodeMeta?>.hasTmdbEpisodeText(): Boolean = any { meta ->
    meta != null && (!meta.overview.isNullOrBlank() || meta.subtitle() != null)
}

internal fun EpisodeDisplayMode.episodeLabel(episode: Episode, index: Int, meta: EpisodeMeta?): String {
    if (this == EpisodeDisplayMode.SOURCE) return episode.name.ifBlank { "第${index + 1}集" }
    val number = if (this == EpisodeDisplayMode.TMDB) meta?.episodeNumber else null
    val label = "第${number ?: EpisodeNumber.parse(episode.name) ?: (index + 1)}集"
    val title = if (this == EpisodeDisplayMode.TMDB) meta?.subtitle() else null
    return if (title == null) label else "$label · $title"
}
