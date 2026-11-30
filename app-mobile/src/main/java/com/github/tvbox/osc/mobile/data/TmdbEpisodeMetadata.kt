package com.github.tvbox.osc.mobile.data

import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Align the current line each time it is opened. TmdbApi caches the raw TV and season responses. */
internal suspend fun loadEpisodeMetadata(tvId: Int, source: PlaySource, vodName: String): List<EpisodeMeta?> = withContext(Dispatchers.IO) {
    if (tvId <= 0 || source.episodes.isEmpty() || !TmdbApi.isConfigured) return@withContext emptyList()
    val seasons = TmdbApi.getTvDetail(tvId).seasons.filter { (it.episodeCount ?: 0) > 0 }.sortedBy { it.seasonNumber }
    if (seasons.isEmpty()) return@withContext emptyList()
    val regular = seasons.filter { it.seasonNumber > 0 }
    val lineSeason = EpisodeNumber.season(source.flag) ?: EpisodeNumber.season(vodName)
    val exact = regular.filter { it.episodeCount == source.episodes.size }
    val completeSeries = regular.size > 1 && regular.sumOf { it.episodeCount ?: 0 } == source.episodes.size
    val preferred = TmdbStore.selectedSeasonFor(tvId)
    val inferred = when {
        regular.size == 1 -> regular.single().seasonNumber
        exact.size == 1 -> exact.single().seasonNumber
        !completeSeries && exact.ifEmpty { regular }.any { it.seasonNumber == preferred } -> preferred
        else -> null
    }
    // For a continuous multi-season listing, a global episode number resolves to a season/local number.
    val ordered = if (completeSeries) regular.flatMap { season ->
        (1..(season.episodeCount ?: 0)).map { season.seasonNumber to it }
    } else emptyList()
    val numbers = source.episodes.map { EpisodeNumber.parse(it.name) }
    val continuous = completeSeries && numbers.toSet() == (1..ordered.size).toSet()
    val coordinates = source.episodes.mapIndexed { index, episode ->
        val n = numbers[index]
        val season = EpisodeNumber.season(episode.name) ?: lineSeason ?: inferred
        when {
            season != null -> season to (n ?: index + 1)
            continuous && n != null -> ordered[n - 1]
            else -> ordered.getOrNull(index)?.takeIf { n == null || it.second == n }
        }
    }
    val available = seasons.map { it.seasonNumber }.toSet()
    val bySeason = coordinates.mapNotNull { it?.first }.distinct().filter { it in available }.associateWith { season ->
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
        val ep = bySeason[season]?.get(number) ?: return@map null
        EpisodeMeta(
            seasonNumber = season, episodeNumber = number, name = ep.name, overview = ep.overview,
            stillPath = ep.stillPath, runtime = ep.runtime, voteAverage = ep.voteAverage, airDate = ep.airDate,
        )
    }.takeIf { items -> items.any { it != null } }.orEmpty()
}

private val placeholder = Regex("""(?i)(?:(?:Episode|Ep\.?|E)\s*\d+|第\s*[0-9零〇一二三四五六七八九十百千两]+\s*[集话話期])""")

// Only a matching leading episode number is redundant; other brackets can be part of the title.
private val bracketedNumber = Regex("""^(?:【\s*(\d{1,4})\s*】|\[\s*(\d{1,4})\s*])\s*""")

private fun EpisodeMeta.subtitle(): String? {
    val raw = name?.trim() ?: return null
    val prefix = bracketedNumber.find(raw)
    val title = if (prefix != null && prefix.groupValues[1].ifEmpty { prefix.groupValues[2] }.toInt() == episodeNumber) {
        raw.substring(prefix.range.last + 1).trim()
    } else raw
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
