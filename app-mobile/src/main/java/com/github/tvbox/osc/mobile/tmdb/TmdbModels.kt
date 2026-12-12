package com.github.tvbox.osc.mobile.tmdb

import org.json.JSONObject

/** TMDB 搜索/列表条目（movie/tv 共用） */
data class TmdbItem(
    val id: Int,
    val title: String?,      // 电影标题
    val name: String?,       // 剧集标题
    val originalTitle: String?,
    val originalName: String?,
    val overview: String?,
    val posterPath: String?,
    val backdropPath: String?,
    val releaseDate: String?,
    val firstAirDate: String?,
    val voteAverage: Double?,
    val voteCount: Int?,
    val mediaType: String?,
    val genreIds: List<Int>?,
    val originalLanguage: String? = null,
    val popularity: Double? = null,
) {
    val displayTitle: String get() = title ?: name ?: "未知"
    val date: String? get() = releaseDate ?: firstAirDate
    val displayOriginalName: String? get() = originalTitle ?: originalName

    companion object {
        fun fromJson(json: JSONObject) = TmdbItem(
            id = json.optInt("id", 0),
            title = json.optStringOrNull("title"),
            name = json.optStringOrNull("name"),
            originalTitle = json.optStringOrNull("original_title"),
            originalName = json.optStringOrNull("original_name"),
            overview = json.optStringOrNull("overview"),
            posterPath = json.optStringOrNull("poster_path"),
            backdropPath = json.optStringOrNull("backdrop_path"),
            releaseDate = json.optStringOrNull("release_date"),
            firstAirDate = json.optStringOrNull("first_air_date"),
            voteAverage = json.optDoubleOrNull("vote_average"),
            voteCount = if (json.has("vote_count") && !json.isNull("vote_count")) json.optInt("vote_count") else null,
            mediaType = json.optStringOrNull("media_type"),
            genreIds = json.optJSONArray("genre_ids")?.let { arr -> List(arr.length()) { arr.optInt(it) } },
            originalLanguage = json.optStringOrNull("original_language"),
            popularity = json.optDoubleOrNull("popularity"),
        )
    }
}

data class TmdbListResponse(
    val page: Int,
    val results: List<TmdbItem>,
    val totalPages: Int,
    val totalResults: Int,
) {
    companion object {
        fun fromJson(json: JSONObject) = TmdbListResponse(
            page = json.optInt("page", 1),
            results = json.optJSONArray("results")?.let { arr ->
                List(arr.length()) { TmdbItem.fromJson(arr.optJSONObject(it)) }
            } ?: emptyList(),
            totalPages = json.optInt("total_pages", 0),
            totalResults = json.optInt("total_results", 0),
        )
    }
}

data class TmdbGenre(val id: Int, val name: String) {
    companion object {
        fun fromJson(json: JSONObject) = TmdbGenre(json.optInt("id", 0), json.optString("name"))
    }
}

data class TmdbProductionCompany(val id: Int, val name: String, val logoPath: String?, val originCountry: String?)

data class TmdbSeasonSummary(
    val id: Int,
    val name: String?,
    val overview: String?,
    val posterPath: String?,
    val seasonNumber: Int,
    val airDate: String?,
    val episodeCount: Int?,
) {
    companion object {
        fun fromJson(json: JSONObject) = TmdbSeasonSummary(
            id = json.optInt("id", 0),
            name = json.optStringOrNull("name"),
            overview = json.optStringOrNull("overview"),
            posterPath = json.optStringOrNull("poster_path"),
            seasonNumber = json.optInt("season_number", 0),
            airDate = json.optStringOrNull("air_date"),
            episodeCount = if (json.has("episode_count") && !json.isNull("episode_count")) json.optInt("episode_count") else null,
        )
    }
}

data class TmdbMovieDetail(
    val id: Int,
    val title: String?,
    val overview: String?,
    val posterPath: String?,
    val backdropPath: String?,
    val releaseDate: String?,
    val voteAverage: Double?,
    val voteCount: Int?,
    val runtime: Int?,
    val genres: List<TmdbGenre>,
    val productionCompanies: List<TmdbProductionCompany>,
    val tagline: String?,
    val homepage: String?,
)

data class TmdbTvDetail(
    val id: Int,
    val name: String?,
    val overview: String?,
    val posterPath: String?,
    val backdropPath: String?,
    val firstAirDate: String?,
    val voteAverage: Double?,
    val voteCount: Int?,
    val episodeRunTime: List<Int>,
    val genres: List<TmdbGenre>,
    val productionCompanies: List<TmdbProductionCompany>,
    val tagline: String?,
    val homepage: String?,
    val numberOfSeasons: Int?,
    val numberOfEpisodes: Int?,
    val seasons: List<TmdbSeasonSummary>,
)

data class TmdbCastMember(
    val id: Int,
    val name: String,
    val character: String?,
    val profilePath: String?,
    val order: Int?,
) {
    companion object {
        fun fromJson(json: JSONObject) = TmdbCastMember(
            id = json.optInt("id", 0),
            name = json.optString("name"),
            character = json.optStringOrNull("character"),
            profilePath = json.optStringOrNull("profile_path"),
            order = if (json.has("order") && !json.isNull("order")) json.optInt("order") else null,
        )
    }
}

data class TmdbCrewMember(
    val id: Int,
    val name: String,
    val job: String?,
    val department: String?,
    val profilePath: String?,
)

data class TmdbCredits(val cast: List<TmdbCastMember>, val crew: List<TmdbCrewMember>)

data class TmdbRole(val creditId: String?, val character: String?, val episodeCount: Int?)
data class TmdbJob(val creditId: String?, val job: String?, val episodeCount: Int?)

data class TmdbAggregateCastMember(
    val id: Int,
    val name: String,
    val profilePath: String?,
    val roles: List<TmdbRole>,
    val totalEpisodeCount: Int?,
    val order: Int?,
)

data class TmdbAggregateCrewMember(
    val id: Int,
    val name: String,
    val profilePath: String?,
    val jobs: List<TmdbJob>,
    val department: String?,
    val totalEpisodeCount: Int?,
)

data class TmdbAggregateCredits(val cast: List<TmdbAggregateCastMember>, val crew: List<TmdbAggregateCrewMember>)

data class TmdbImage(
    val filePath: String?,
    val aspectRatio: Double?,
    val height: Int?,
    val width: Int?,
    val voteAverage: Double?,
    val voteCount: Int?,
    val iso3166_1: String?,
    val iso639_1: String?,
) {
    companion object {
        fun fromJson(json: JSONObject) = TmdbImage(
            filePath = json.optStringOrNull("file_path"),
            aspectRatio = json.optDoubleOrNull("aspect_ratio"),
            height = if (json.has("height") && !json.isNull("height")) json.optInt("height") else null,
            width = if (json.has("width") && !json.isNull("width")) json.optInt("width") else null,
            voteAverage = json.optDoubleOrNull("vote_average"),
            voteCount = if (json.has("vote_count") && !json.isNull("vote_count")) json.optInt("vote_count") else null,
            iso3166_1 = json.optStringOrNull("iso_3166_1"),
            iso639_1 = json.optStringOrNull("iso_639_1"),
        )
    }
}

data class TmdbImages(val backdrops: List<TmdbImage>, val posters: List<TmdbImage>, val logos: List<TmdbImage>)

data class TmdbVideo(
    val id: String,
    val key: String?,
    val name: String?,
    val site: String?,
    val type: String?,
    val official: Boolean?,
    val publishedAt: String?,
) {
    val youtubeUrl: String? get() = if (key != null && site == "YouTube") "https://www.youtube.com/watch?v=$key" else null
}

data class TmdbVideos(val results: List<TmdbVideo>)

data class TmdbExternalIds(
    val imdbId: String?,
    val facebookId: String?,
    val instagramId: String?,
    val twitterId: String?,
    val tvdbId: Int?,
    val wikidataId: String?,
) {
    val imdbUrl: String? get() = imdbId?.let { "https://www.imdb.com/title/$it" }
}

data class TmdbKeyword(val id: Int, val name: String)
data class TmdbKeywords(val results: List<TmdbKeyword>)

data class TmdbEpisodeDetail(
    val id: Int,
    val name: String?,
    val overview: String?,
    val stillPath: String?,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val airDate: String?,
    val voteAverage: Double?,
    val voteCount: Int?,
    val runtime: Int?,
    val crew: List<TmdbCrewMember>?,
    val guestStars: List<TmdbCastMember>?,
) {
    companion object {
        fun fromJson(json: JSONObject) = TmdbEpisodeDetail(
            id = json.optInt("id", 0),
            name = json.optStringOrNull("name"),
            overview = json.optStringOrNull("overview"),
            stillPath = json.optStringOrNull("still_path"),
            seasonNumber = if (json.has("season_number") && !json.isNull("season_number")) json.optInt("season_number") else null,
            episodeNumber = if (json.has("episode_number") && !json.isNull("episode_number")) json.optInt("episode_number") else null,
            airDate = json.optStringOrNull("air_date"),
            voteAverage = json.optDoubleOrNull("vote_average"),
            voteCount = if (json.has("vote_count") && !json.isNull("vote_count")) json.optInt("vote_count") else null,
            runtime = if (json.has("runtime") && !json.isNull("runtime")) json.optInt("runtime") else null,
            crew = json.optJSONArray("crew")?.let { arr ->
                List(arr.length()) {
                    val o = arr.optJSONObject(it)
                    TmdbCrewMember(o.optInt("id", 0), o.optString("name"), o.optStringOrNull("job"), o.optStringOrNull("department"), o.optStringOrNull("profile_path"))
                }
            },
            guestStars = json.optJSONArray("guest_stars")?.let { arr ->
                List(arr.length()) { TmdbCastMember.fromJson(arr.optJSONObject(it)) }
            },
        )
    }
}

data class TmdbSeasonDetail(
    val id: Int,
    val name: String?,
    val overview: String?,
    val posterPath: String?,
    val seasonNumber: Int,
    val airDate: String?,
    val episodes: List<TmdbEpisodeDetail>,
)

data class TmdbPersonSearchItem(
    val id: Int,
    val name: String,
    val profilePath: String?,
    val knownForDepartment: String?,
    val popularity: Double?,
    val knownFor: List<TmdbItem>?,
)

data class TmdbPersonListResponse(
    val page: Int,
    val results: List<TmdbPersonSearchItem>,
    val totalPages: Int,
    val totalResults: Int,
)

data class TmdbPersonDetail(
    val id: Int,
    val name: String,
    val biography: String?,
    val birthday: String?,
    val deathday: String?,
    val placeOfBirth: String?,
    val profilePath: String?,
    val knownForDepartment: String?,
    val popularity: Double?,
    val gender: Int?,
    val alsoKnownAs: List<String>?,
    val homepage: String?,
    val imdbId: String?,
) {
    val genderText: String
        get() = when (gender) {
            1 -> "女性"; 2 -> "男性"; 3 -> "非二元"; else -> "未知"
        }
}

data class TmdbPersonCreditEntry(
    val id: Int,
    val title: String?,
    val name: String?,
    val character: String?,
    val job: String?,
    val department: String?,
    val posterPath: String?,
    val backdropPath: String?,
    val releaseDate: String?,
    val firstAirDate: String?,
    val voteAverage: Double?,
    val mediaType: String?,
    val episodeCount: Int?,
    val popularity: Double? = null,
) {
    val displayTitle: String get() = title ?: name ?: "未知"
    val date: String? get() = releaseDate ?: firstAirDate
}

data class TmdbPersonCredits(
    val cast: List<TmdbPersonCreditEntry>,
    val crew: List<TmdbPersonCreditEntry>,
)

data class TmdbPersonImages(val profiles: List<TmdbImage>)

internal fun JSONObject.optStringOrNull(key: String): String? =
    if (has(key) && !isNull(key)) optString(key) else null

internal fun JSONObject.optDoubleOrNull(key: String): Double? =
    if (has(key) && !isNull(key)) {
        val d = optDouble(key, Double.NaN)
        if (d.isNaN()) null else d
    } else null
