package com.github.tvbox.osc.mobile.tmdb

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * TMDB API 服务：Bearer Access Token 认证，资料默认中文；完整图库不按语言过滤。
 */
object TmdbApi {

    private const val BASE_URL = "https://api.themoviedb.org/3"
    private const val IMAGE_BASE_URL = "https://image.tmdb.org/t/p"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    val accessToken: String get() = TmdbStore.accessToken
    val isConfigured: Boolean get() = accessToken.isNotEmpty()

    val apiUrl: String
        get() {
            val proxy = TmdbStore.apiProxy
            if (proxy.isEmpty()) return BASE_URL
            var url = proxy.trimEnd('/')
            if (!url.endsWith("/3")) url = "$url/3"
            return url
        }

    val imageUrlBase: String
        get() {
            val proxy = TmdbStore.imageProxy
            if (proxy.isEmpty()) return IMAGE_BASE_URL
            var url = proxy.trimEnd('/')
            if (!url.endsWith("/t/p")) url = "$url/t/p"
            return url
        }

    fun getImageUrl(path: String?, size: String = "w500"): String {
        if (path.isNullOrEmpty()) return ""
        if (path.startsWith("http://") || path.startsWith("https://")) return path
        return "$imageUrlBase/$size$path"
    }

    /** 先查本地缓存（见 [TmdbResponseCache]），没有或过期才联网 */
    private suspend fun request(
        endpoint: String,
        query: Map<String, String?> = emptyMap(),
        defaultLanguage: Boolean = true,
    ): JSONObject = withContext(Dispatchers.IO) {
        // Separate unfiltered artwork from older language-filtered (and often empty) cache entries.
        val key = TmdbResponseCache.key(endpoint, query) + if (defaultLanguage) "" else "&image_languages=all"
        JSONObject(TmdbResponseCache.get(endpoint, key) { network(endpoint, query, defaultLanguage) })
    }

    /** 只有 2xx 且是合法 JSON 才返回，失败的响应不会进缓存 */
    private suspend fun network(endpoint: String, query: Map<String, String?>, defaultLanguage: Boolean): String = withContext(Dispatchers.IO) {
        val httpUrl = okhttp3.HttpUrl.parse("$apiUrl$endpoint") ?: throw IllegalStateException("非法 TMDB 地址")
        val builder = httpUrl.newBuilder()
        if (defaultLanguage && query["language"] == null) builder.addQueryParameter("language", "zh-CN")
        query.forEach { (k, v) -> if (v != null) builder.addQueryParameter(k, v) }
        val request = Request.Builder()
            .url(builder.build())
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body()?.string().orEmpty()
            if (!response.isSuccessful) throw IllegalStateException("TMDB 请求失败: HTTP ${response.code()}")
            JSONObject(body)
            body
        }
    }

    /** Additional native detail data: certifications, studios and aggregate credits. */
    internal suspend fun detailSupplement(endpoint: String, query: Map<String, String>): JSONObject {
        require(detailEndpoints.matches(endpoint))
        return request(endpoint, query.filterKeys { it in detailQueryKeys })
    }

    private val detailEndpoints = Regex("/(?:movie/[0-9]+(?:/videos)?|tv/[0-9]+(?:/videos|/season/[0-9]+)?|person/[0-9]+)")
    private val detailQueryKeys = setOf("language", "append_to_response", "include_image_language")

    /** Typed brand metadata requests; no arbitrary endpoint is accepted. */
    internal suspend fun companyLogo(companyId: Int): String? {
        require(companyId > 0)
        return request("/company/$companyId").optStringOrNull("logo_path")
    }

    internal suspend fun networkLogo(networkId: Int): String? {
        require(networkId > 0)
        return request("/network/$networkId").optStringOrNull("logo_path")
    }

    /** 清掉全部 TMDB 本地缓存（存储页「TMDB 资料」） */
    fun clearCache() = TmdbResponseCache.clear()

    // ---------- 搜索 ----------
    suspend fun searchMovie(query: String, page: Int = 1) =
        TmdbListResponse.fromJson(request("/search/movie", mapOf("query" to query, "page" to page.toString())))

    suspend fun searchTv(query: String, page: Int = 1) =
        TmdbListResponse.fromJson(request("/search/tv", mapOf("query" to query, "page" to page.toString())))

    /** IMDb id 反查：/find 外部 id，返回对应类型的首个命中 */
    suspend fun findByImdb(imdbId: String, isMovie: Boolean): TmdbItem? {
        val j = request("/find/$imdbId", mapOf("external_source" to "imdb_id"))
        val key = if (isMovie) "movie_results" else "tv_results"
        val arr = j.optJSONArray(key) ?: return null
        return arr.optJSONObject(0)?.let { TmdbItem.fromJson(it) }
    }

    suspend fun searchMulti(query: String, page: Int = 1) =
        TmdbListResponse.fromJson(request("/search/multi", mapOf("query" to query, "page" to page.toString())))

    suspend fun searchPerson(query: String, page: Int = 1): TmdbPersonListResponse {
        val json = request("/search/person", mapOf("query" to query, "page" to page.toString()))
        return TmdbPersonListResponse(
            page = json.optInt("page", 1),
            results = json.optJSONArray("results")?.let { arr ->
                List(arr.length()) {
                    val o = arr.optJSONObject(it)
                    TmdbPersonSearchItem(
                        id = o.optInt("id", 0),
                        name = o.optString("name"),
                        profilePath = o.optStringOrNull("profile_path"),
                        knownForDepartment = o.optStringOrNull("known_for_department"),
                        popularity = o.optDoubleOrNull("popularity"),
                        knownFor = o.optJSONArray("known_for")?.let { k ->
                            List(k.length()) { TmdbItem.fromJson(k.optJSONObject(it)) }
                        },
                    )
                }
            } ?: emptyList(),
            totalPages = json.optInt("total_pages", 0),
            totalResults = json.optInt("total_results", 0),
        )
    }

    // ---------- 详情 ----------
    suspend fun getMovieDetail(movieId: Int): TmdbMovieDetail {
        val j = request("/movie/$movieId")
        return TmdbMovieDetail(
            id = j.optInt("id", 0),
            title = j.optStringOrNull("title"),
            overview = j.optStringOrNull("overview"),
            posterPath = j.optStringOrNull("poster_path"),
            backdropPath = j.optStringOrNull("backdrop_path"),
            releaseDate = j.optStringOrNull("release_date"),
            voteAverage = j.optDoubleOrNull("vote_average"),
            voteCount = if (j.has("vote_count") && !j.isNull("vote_count")) j.optInt("vote_count") else null,
            runtime = if (j.has("runtime") && !j.isNull("runtime")) j.optInt("runtime") else null,
            genres = j.optJSONArray("genres")?.let { arr -> List(arr.length()) { TmdbGenre.fromJson(arr.optJSONObject(it)) } } ?: emptyList(),
            productionCompanies = j.optJSONArray("production_companies")?.let { arr ->
                List(arr.length()) {
                    val o = arr.optJSONObject(it)
                    TmdbProductionCompany(o.optInt("id", 0), o.optString("name"), o.optStringOrNull("logo_path"), o.optStringOrNull("origin_country"))
                }
            } ?: emptyList(),
            tagline = j.optStringOrNull("tagline"),
            homepage = j.optStringOrNull("homepage"),
        )
    }

    suspend fun getTvDetail(tvId: Int): TmdbTvDetail {
        val j = request("/tv/$tvId")
        return TmdbTvDetail(
            id = j.optInt("id", 0),
            name = j.optStringOrNull("name"),
            overview = j.optStringOrNull("overview"),
            posterPath = j.optStringOrNull("poster_path"),
            backdropPath = j.optStringOrNull("backdrop_path"),
            firstAirDate = j.optStringOrNull("first_air_date"),
            voteAverage = j.optDoubleOrNull("vote_average"),
            voteCount = if (j.has("vote_count") && !j.isNull("vote_count")) j.optInt("vote_count") else null,
            episodeRunTime = j.optJSONArray("episode_run_time")?.let { arr ->
                List(arr.length()) { arr.optInt(it) }
            } ?: emptyList(),
            genres = j.optJSONArray("genres")?.let { arr -> List(arr.length()) { TmdbGenre.fromJson(arr.optJSONObject(it)) } } ?: emptyList(),
            productionCompanies = j.optJSONArray("production_companies")?.let { arr ->
                List(arr.length()) {
                    val o = arr.optJSONObject(it)
                    TmdbProductionCompany(o.optInt("id", 0), o.optString("name"), o.optStringOrNull("logo_path"), o.optStringOrNull("origin_country"))
                }
            } ?: emptyList(),
            tagline = j.optStringOrNull("tagline"),
            homepage = j.optStringOrNull("homepage"),
            numberOfSeasons = if (j.has("number_of_seasons") && !j.isNull("number_of_seasons")) j.optInt("number_of_seasons") else null,
            numberOfEpisodes = if (j.has("number_of_episodes") && !j.isNull("number_of_episodes")) j.optInt("number_of_episodes") else null,
            seasons = j.optJSONArray("seasons")?.let { arr ->
                List(arr.length()) { TmdbSeasonSummary.fromJson(arr.optJSONObject(it)) }
            } ?: emptyList(),
        )
    }

    // ---------- 演职员 ----------
    suspend fun getMovieCredits(movieId: Int): TmdbCredits = credits("/movie/$movieId/credits")
    suspend fun getTvCredits(tvId: Int): TmdbCredits = credits("/tv/$tvId/credits")

    private suspend fun credits(endpoint: String): TmdbCredits {
        val j = request(endpoint)
        return TmdbCredits(
            cast = j.optJSONArray("cast")?.let { arr -> List(arr.length()) { TmdbCastMember.fromJson(arr.optJSONObject(it)) } } ?: emptyList(),
            crew = j.optJSONArray("crew")?.let { arr ->
                List(arr.length()) {
                    val o = arr.optJSONObject(it)
                    TmdbCrewMember(o.optInt("id", 0), o.optString("name"), o.optStringOrNull("job"), o.optStringOrNull("department"), o.optStringOrNull("profile_path"))
                }
            } ?: emptyList(),
        )
    }

    suspend fun getTvAggregateCredits(tvId: Int): TmdbAggregateCredits = aggregateCredits("/tv/$tvId/aggregate_credits")
    suspend fun getTvSeasonAggregateCredits(tvId: Int, seasonNumber: Int): TmdbAggregateCredits =
        aggregateCredits("/tv/$tvId/season/$seasonNumber/aggregate_credits")

    private suspend fun aggregateCredits(endpoint: String): TmdbAggregateCredits {
        val j = request(endpoint)
        return TmdbAggregateCredits(
            cast = j.optJSONArray("cast")?.let { arr ->
                List(arr.length()) {
                    val o = arr.optJSONObject(it)
                    TmdbAggregateCastMember(
                        id = o.optInt("id", 0),
                        name = o.optString("name"),
                        profilePath = o.optStringOrNull("profile_path"),
                        roles = o.optJSONArray("roles")?.let { r ->
                            List(r.length()) {
                                val ro = r.optJSONObject(it)
                                TmdbRole(ro.optStringOrNull("credit_id"), ro.optStringOrNull("character"), if (ro.has("episode_count") && !ro.isNull("episode_count")) ro.optInt("episode_count") else null)
                            }
                        } ?: emptyList(),
                        totalEpisodeCount = if (o.has("total_episode_count") && !o.isNull("total_episode_count")) o.optInt("total_episode_count") else null,
                        order = if (o.has("order") && !o.isNull("order")) o.optInt("order") else null,
                    )
                }
            } ?: emptyList(),
            crew = j.optJSONArray("crew")?.let { arr ->
                List(arr.length()) {
                    val o = arr.optJSONObject(it)
                    TmdbAggregateCrewMember(
                        id = o.optInt("id", 0),
                        name = o.optString("name"),
                        profilePath = o.optStringOrNull("profile_path"),
                        jobs = o.optJSONArray("jobs")?.let { r ->
                            List(r.length()) {
                                val ro = r.optJSONObject(it)
                                TmdbJob(ro.optStringOrNull("credit_id"), ro.optStringOrNull("job"), if (ro.has("episode_count") && !ro.isNull("episode_count")) ro.optInt("episode_count") else null)
                            }
                        } ?: emptyList(),
                        department = o.optStringOrNull("department"),
                        totalEpisodeCount = if (o.has("total_episode_count") && !o.isNull("total_episode_count")) o.optInt("total_episode_count") else null,
                    )
                }
            } ?: emptyList(),
        )
    }

    // ---------- 图片 ----------
    suspend fun getMovieImages(movieId: Int, allLanguages: Boolean = false): TmdbImages =
        images("/movie/$movieId/images", allLanguages)

    suspend fun getTvImages(tvId: Int, allLanguages: Boolean = false): TmdbImages =
        images("/tv/$tvId/images", allLanguages)

    suspend fun getTvSeasonImages(tvId: Int, seasonNumber: Int): TmdbImages =
        images("/tv/$tvId/season/$seasonNumber/images", allLanguages = false)

    private suspend fun images(endpoint: String, allLanguages: Boolean): TmdbImages {
        val query = if (allLanguages) emptyMap() else mapOf("include_image_language" to "zh-CN,zh,en,null")
        val j = request(endpoint, query, defaultLanguage = !allLanguages)
        fun list(key: String) = j.optJSONArray(key)?.let { arr -> List(arr.length()) { TmdbImage.fromJson(arr.optJSONObject(it)) } } ?: emptyList()
        return TmdbImages(backdrops = list("backdrops"), posters = list("posters"), logos = list("logos"))
    }

    // ---------- 视频 ----------
    suspend fun getMovieVideos(movieId: Int): TmdbVideos = videos("/movie/$movieId/videos")
    suspend fun getTvVideos(tvId: Int): TmdbVideos = videos("/tv/$tvId/videos")

    private suspend fun videos(endpoint: String): TmdbVideos {
        val j = request(endpoint)
        return TmdbVideos(
            results = j.optJSONArray("results")?.let { arr ->
                List(arr.length()) {
                    val o = arr.optJSONObject(it)
                    TmdbVideo(
                        id = o.optString("id"),
                        key = o.optStringOrNull("key"),
                        name = o.optStringOrNull("name"),
                        site = o.optStringOrNull("site"),
                        type = o.optStringOrNull("type"),
                        official = if (o.has("official") && !o.isNull("official")) o.optBoolean("official") else null,
                        publishedAt = o.optStringOrNull("published_at"),
                    )
                }
            } ?: emptyList(),
        )
    }

    // ---------- 外部 ID / 关键词 ----------
    suspend fun getMovieExternalIds(movieId: Int): TmdbExternalIds = externalIds("/movie/$movieId/external_ids")
    suspend fun getTvExternalIds(tvId: Int): TmdbExternalIds = externalIds("/tv/$tvId/external_ids")
    suspend fun getPersonExternalIds(personId: Int): TmdbExternalIds = externalIds("/person/$personId/external_ids")

    private suspend fun externalIds(endpoint: String): TmdbExternalIds {
        val j = request(endpoint)
        return TmdbExternalIds(
            imdbId = j.optStringOrNull("imdb_id"),
            facebookId = j.optStringOrNull("facebook_id"),
            instagramId = j.optStringOrNull("instagram_id"),
            twitterId = j.optStringOrNull("twitter_id"),
            tvdbId = if (j.has("tvdb_id") && !j.isNull("tvdb_id")) j.optInt("tvdb_id") else null,
            wikidataId = j.optStringOrNull("wikidata_id"),
        )
    }

    suspend fun getMovieKeywords(movieId: Int): TmdbKeywords = keywords("/movie/$movieId/keywords")
    suspend fun getTvKeywords(tvId: Int): TmdbKeywords = keywords("/tv/$tvId/keywords")

    private suspend fun keywords(endpoint: String): TmdbKeywords {
        val j = request(endpoint)
        val list = j.optJSONArray("results") ?: j.optJSONArray("keywords")
        return TmdbKeywords(
            results = list?.let { arr ->
                List(arr.length()) {
                    val o = arr.optJSONObject(it)
                    TmdbKeyword(o.optInt("id", 0), o.optString("name"))
                }
            } ?: emptyList(),
        )
    }

    // ---------- 推荐 / 相似 ----------
    suspend fun getMovieRecommendations(movieId: Int, page: Int = 1) =
        TmdbListResponse.fromJson(request("/movie/$movieId/recommendations", mapOf("page" to page.toString())))

    suspend fun getTvRecommendations(tvId: Int, page: Int = 1) =
        TmdbListResponse.fromJson(request("/tv/$tvId/recommendations", mapOf("page" to page.toString())))

    suspend fun getMovieSimilar(movieId: Int, page: Int = 1) =
        TmdbListResponse.fromJson(request("/movie/$movieId/similar", mapOf("page" to page.toString())))

    suspend fun getTvSimilar(tvId: Int, page: Int = 1) =
        TmdbListResponse.fromJson(request("/tv/$tvId/similar", mapOf("page" to page.toString())))

    // ---------- 季 ----------
    suspend fun getTvSeasonDetail(tvId: Int, seasonNumber: Int): TmdbSeasonDetail {
        val j = request("/tv/$tvId/season/$seasonNumber")
        return TmdbSeasonDetail(
            id = j.optInt("id", 0),
            name = j.optStringOrNull("name"),
            overview = j.optStringOrNull("overview"),
            posterPath = j.optStringOrNull("poster_path"),
            seasonNumber = j.optInt("season_number", 0),
            airDate = j.optStringOrNull("air_date"),
            episodes = j.optJSONArray("episodes")?.let { arr ->
                List(arr.length()) { TmdbEpisodeDetail.fromJson(arr.optJSONObject(it)) }
            } ?: emptyList(),
        )
    }

    // ---------- 趋势 / 热门 ----------
    suspend fun getTrending(mediaType: String = "all", timeWindow: String = "day", page: Int = 1) =
        TmdbListResponse.fromJson(request("/trending/$mediaType/$timeWindow", mapOf("page" to page.toString())))

    suspend fun getPopularMovies(page: Int = 1) =
        TmdbListResponse.fromJson(request("/movie/popular", mapOf("page" to page.toString())))

    suspend fun getPopularTv(page: Int = 1) =
        TmdbListResponse.fromJson(request("/tv/popular", mapOf("page" to page.toString())))

    // ---------- 发现（按厂商 / 语言 / 评分 / 年代筛选） ----------
    /**
     * /discover/{tv|movie}。[filters] 直接透传 TMDB 参数，例如
     * with_networks、with_original_language、with_genres、vote_average.gte、vote_count.gte、
     * first_air_date.gte、primary_release_date.gte、sort_by。
     */
    suspend fun discover(isMovie: Boolean, filters: Map<String, String> = emptyMap(), page: Int = 1): TmdbListResponse {
        val query = LinkedHashMap<String, String?>()
        query["sort_by"] = "popularity.desc"
        query["include_adult"] = "false"
        filters.forEach { (k, v) -> if (v.isNotBlank()) query[k] = v }
        query["page"] = page.toString()
        return TmdbListResponse.fromJson(request(if (isMovie) "/discover/movie" else "/discover/tv", query))
    }

    suspend fun discoverTv(filters: Map<String, String> = emptyMap(), page: Int = 1) = discover(false, filters, page)

    suspend fun discoverMovie(filters: Map<String, String> = emptyMap(), page: Int = 1) = discover(true, filters, page)

    // ---------- 人物 ----------
    suspend fun getPersonDetail(personId: Int): TmdbPersonDetail {
        val j = request("/person/$personId")
        return TmdbPersonDetail(
            id = j.optInt("id", 0),
            name = j.optString("name"),
            biography = j.optStringOrNull("biography"),
            birthday = j.optStringOrNull("birthday"),
            deathday = j.optStringOrNull("deathday"),
            placeOfBirth = j.optStringOrNull("place_of_birth"),
            profilePath = j.optStringOrNull("profile_path"),
            knownForDepartment = j.optStringOrNull("known_for_department"),
            popularity = j.optDoubleOrNull("popularity"),
            gender = if (j.has("gender") && !j.isNull("gender")) j.optInt("gender") else null,
            alsoKnownAs = j.optJSONArray("also_known_as")?.let { arr -> List(arr.length()) { arr.optString(it) } },
            homepage = j.optStringOrNull("homepage"),
            imdbId = j.optStringOrNull("imdb_id"),
        )
    }

    suspend fun getPersonCombinedCredits(personId: Int): TmdbPersonCredits {
        val j = request("/person/$personId/combined_credits")
        fun entries(key: String) = j.optJSONArray(key)?.let { arr ->
            List(arr.length()) {
                val o = arr.optJSONObject(it)
                TmdbPersonCreditEntry(
                    id = o.optInt("id", 0),
                    title = o.optStringOrNull("title"),
                    name = o.optStringOrNull("name"),
                    character = o.optStringOrNull("character"),
                    job = o.optStringOrNull("job"),
                    department = o.optStringOrNull("department"),
                    posterPath = o.optStringOrNull("poster_path"),
                    backdropPath = o.optStringOrNull("backdrop_path"),
                    releaseDate = o.optStringOrNull("release_date"),
                    firstAirDate = o.optStringOrNull("first_air_date"),
                    voteAverage = o.optDoubleOrNull("vote_average"),
                    mediaType = o.optStringOrNull("media_type"),
                    episodeCount = if (o.has("episode_count") && !o.isNull("episode_count")) o.optInt("episode_count") else null,
                    popularity = o.optDoubleOrNull("popularity"),
                )
            }
        } ?: emptyList()
        return TmdbPersonCredits(cast = entries("cast"), crew = entries("crew"))
    }

    suspend fun getPersonImages(personId: Int): TmdbPersonImages {
        val j = request("/person/$personId/images")
        return TmdbPersonImages(
            profiles = j.optJSONArray("profiles")?.let { arr ->
                List(arr.length()) { TmdbImage.fromJson(arr.optJSONObject(it)) }
            } ?: emptyList(),
        )
    }
}
