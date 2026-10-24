package com.github.tvbox.osc.mobile.tmdb

import android.util.Log

/** 匹配结果 */
data class TmdbMatchResult(
    val id: Int,
    val title: String,
    val isMovie: Boolean,
    val matchScore: Double,
    val posterPath: String?,
    val releaseDate: String?,
    val voteAverage: Double?,
)

/** 区分「没有结果」和「请求失败」 */
sealed class TmdbMatchOutcome {
    data class Matched(val result: TmdbMatchResult) : TmdbMatchOutcome()
    data object NotFound : TmdbMatchOutcome()
    data object Failed : TmdbMatchOutcome()
}

/**
 * TMDB 智能匹配，一比一移植 PeekPro TmdbMatcher 的打分逻辑。
 */
object TmdbMatcher {

    private const val TAG = "TmdbMatcher"

    private val cache = HashMap<String, TmdbMatchResult?>()

    fun clearCache() = cache.clear()

    suspend fun match(title: String, year: String? = null, preferMovie: Boolean? = null): TmdbMatchResult? =
        try {
            resolve(title, year, preferMovie)
        } catch (e: Exception) {
            Log.w(TAG, "匹配失败: $e")
            null
        }

    suspend fun matchOutcome(title: String, year: String? = null, preferMovie: Boolean? = null): TmdbMatchOutcome =
        try {
            val result = resolve(title, year, preferMovie)
            if (result == null) TmdbMatchOutcome.NotFound else TmdbMatchOutcome.Matched(result)
        } catch (e: Exception) {
            Log.w(TAG, "匹配请求失败: $e")
            TmdbMatchOutcome.Failed
        }

    private suspend fun resolve(title: String, year: String?, preferMovie: Boolean?): TmdbMatchResult? {
        if (title.isEmpty()) return null

        val cacheKey = "$title|$year|$preferMovie"
        if (cache.containsKey(cacheKey)) return cache[cacheKey]

        val processed = preprocessTitle(title)
        val effectiveYear = year ?: processed.extractedYear

        var best: TmdbMatchResult? = searchAndScore(processed.cleanTitle, effectiveYear, preferMovie)
        if (best == null && processed.cleanTitle != title) {
            best = searchAndScore(title, effectiveYear, preferMovie)
        }
        if (best == null && processed.mainTitle != processed.cleanTitle) {
            best = searchAndScore(processed.mainTitle, effectiveYear, preferMovie)
        }

        cache[cacheKey] = best
        return best
    }

    private suspend fun searchAndScore(query: String, year: String?, preferMovie: Boolean?): TmdbMatchResult? {
        if (query.isEmpty()) return null

        val response = TmdbApi.searchMulti(query)
        if (response.results.isEmpty()) return null

        val scored = response.results
            .filter { it.mediaType == "movie" || it.mediaType == "tv" }
            .map { item ->
                val isMovie = item.mediaType == "movie"
                TmdbMatchResult(
                    id = item.id,
                    title = item.displayTitle,
                    isMovie = isMovie,
                    matchScore = calculateMatchScore(
                        query = query,
                        resultTitle = item.displayTitle,
                        resultOriginalTitle = null,
                        queryYear = year,
                        resultYear = extractYear(item.releaseDate ?: item.firstAirDate),
                        voteAverage = item.voteAverage,
                        voteCount = item.voteCount ?: 0,
                        isMovie = isMovie,
                        preferMovie = preferMovie,
                    ),
                    posterPath = item.posterPath,
                    releaseDate = item.releaseDate ?: item.firstAirDate,
                    voteAverage = item.voteAverage,
                )
            }
        if (scored.isEmpty()) return null

        val sorted = scored.sortedByDescending { it.matchScore }
        sorted.take(3).forEachIndexed { i, r ->
            Log.d(TAG, "#${i + 1} ${r.title} (${if (r.isMovie) "电影" else "剧集"}) - 分数: ${"%.1f".format(r.matchScore)}")
        }

        val best = sorted.first()
        if (best.matchScore >= 30) return best
        Log.d(TAG, "最高分数 ${"%.1f".format(best.matchScore)} 低于阈值 30，放弃匹配")
        return null
    }

    private fun calculateMatchScore(
        query: String,
        resultTitle: String,
        resultOriginalTitle: String?,
        queryYear: String?,
        resultYear: String?,
        voteAverage: Double?,
        voteCount: Int,
        isMovie: Boolean,
        preferMovie: Boolean?,
    ): Double {
        var score = 0.0

        val nq = normalizeForMatch(query)
        val nt = normalizeForMatch(resultTitle)
        val no = resultOriginalTitle?.let { normalizeForMatch(it) }

        // 标题匹配（最高 50）
        score += when {
            nq == nt -> 50.0
            no != null && nq == no -> 48.0
            nt.contains(nq) || nq.contains(nt) -> {
                val ratio = minOf(nq.length, nt.length).toDouble() / maxOf(nq.length, nt.length)
                30 + ratio * 15
            }
            no != null && (no.contains(nq) || nq.contains(no)) -> {
                val ratio = minOf(nq.length, no.length).toDouble() / maxOf(nq.length, no.length)
                28 + ratio * 15
            }
            else -> {
                val similarity = similarity(nq, nt)
                var s = similarity * 40
                if (no != null) {
                    val os = similarity(nq, no)
                    if (os > similarity) s += (os - similarity) * 10
                }
                s
            }
        }

        // 年份匹配（最高 20）
        if (queryYear != null && resultYear != null) {
            if (queryYear == resultYear) {
                score += 20
            } else {
                val diff = (queryYear.toIntOrNull() ?: 0) - (resultYear.toIntOrNull() ?: 0)
                score += when (absOf(diff)) {
                    1 -> 15.0; 2 -> 10.0; else -> 0.0
                }
            }
        }

        // 热度与评分加成（最高 15）
        if (voteAverage != null && voteAverage > 0) score += (voteAverage / 10) * 5
        score += when {
            voteCount > 1000 -> 10.0
            voteCount > 100 -> 6.0
            voteCount > 10 -> 3.0
            else -> 0.0
        }

        // 类型偏好（最高 15）
        if (preferMovie != null) {
            if (preferMovie == isMovie) score += 15
        } else {
            if (query.contains("电影") && isMovie) score += 10
            if ((query.contains("剧") || query.contains("季") || query.contains("集")) && !isMovie) score += 10
        }

        return score
    }

    private data class ProcessedTitle(val cleanTitle: String, val mainTitle: String, val extractedYear: String?)

    private fun preprocessTitle(title: String): ProcessedTitle {
        var cleanTitle = title
        var extractedYear: String? = null

        // 1. 提取年份：(2024) [2024] 2024年 【2024】
        val yearPatterns = listOf(
            Regex("""[\(（\[【](\d{4})[\)）\]】]"""),
            Regex("""(\d{4})年"""),
            Regex("""\.(\d{4})\."""),
            Regex("""\s(\d{4})\s*$"""),
        )
        for (pattern in yearPatterns) {
            val m = pattern.find(cleanTitle)
            if (m != null) {
                val year = m.groupValues.getOrNull(1)
                val yearInt = year?.toIntOrNull()
                if (yearInt != null && yearInt in 1900..2100) {
                    extractedYear = year
                    cleanTitle = cleanTitle.replaceFirst(m.value, " ")
                    break
                }
            }
        }

        // 2. 移除常见后缀标记
        val suffixPatterns = listOf(
            Regex("""[\[\(（【]?\s*(4K|1080[pP]|720[pP]|2160[pP]|HDR|蓝光|超清|高清|标清|HD|BD|DVD)\s*[\]\)）】]?""", RegexOption.IGNORE_CASE),
            Regex("""[\[\(（【]?\s*(WEB-?DL|BluRay|BDRip|HDRip|WEBRip|HDTV|DVDRip)\s*[\]\)）】]?""", RegexOption.IGNORE_CASE),
            Regex("""[\[\(（【]?\s*(中字|中英|双语|国语|粤语|日语|韩语|英语|字幕组?|特效)\s*[\]\)）】]?"""),
            Regex("""[\[\(（【]?\s*(第?\d+[-~至到]\d+集?|全\d+集?|共\d+集?|更新至?\d+集?|完结|连载中?)\s*[\]\)）】]?"""),
            Regex("""[\[\(（【]?\s*(第?[一二三四五六七八九十\d]+季)\s*[\]\)）】]?"""),
            Regex("""\s*[sS]\d+[eE]?\d*"""),
            Regex("""[\[\(（【]?\s*(剧场版|电影版|完整版|加长版|导演剪辑版?|未删减|删减版?)\s*[\]\)）】]?"""),
            Regex("""[\[\(（【]?\s*(豆瓣评分?[:：]?\d+\.?\d*)\s*[\]\)）】]?"""),
            Regex("""[\[\(（【]?\s*(臻彩|IMAX|3D|杜比|杜比全景声|杜比视界|DTS|Atmos|全景声|巨幕|激光|CINITY|中国巨幕|CGS|ScreenX|MX4D|4DX|D-BOX|LUXE)\s*[\]\)）】]?""", RegexOption.IGNORE_CASE),
            Regex("""[\[\(（【]?\s*(Netflix|Disney\+?|Amazon|HBO|Apple\s*TV\+?|优酷|爱奇艺|腾讯|芒果|B站|哔哩哔哩|独播|首播|热播|热映)\s*[\]\)）】]?""", RegexOption.IGNORE_CASE),
        )
        for (pattern in suffixPatterns) cleanTitle = cleanTitle.replace(pattern, " ")

        // 3. 提取主标题（处理副标题）
        var mainTitle = cleanTitle
        for (sep in listOf("：", ":", " - ", "—", "·", "/", "|")) {
            if (cleanTitle.contains(sep)) {
                val first = cleanTitle.split(sep).firstOrNull()
                if (!first.isNullOrBlank() && first.trim().length >= 2) {
                    mainTitle = first.trim()
                    break
                }
            }
        }

        // 4. 清理多余空格与括号
        cleanTitle = cleanTitle.replace(Regex("""[\[\]【】（）()]+"""), " ").replace(Regex("""\s+"""), " ").trim()
        mainTitle = mainTitle.replace(Regex("""[\[\]【】（）()]+"""), " ").replace(Regex("""\s+"""), " ").trim()

        return ProcessedTitle(cleanTitle, mainTitle, extractedYear)
    }

    private fun normalizeForMatch(s: String): String =
        s.lowercase()
            .replace(Regex("""[\s\-_\.·:：]+"""), "")
            .replace(Regex("""[！!？?，,。\.、；;]"""), "")
            .replace("the", "")
            .replace("a ", "")
            .trim()

    /** Jaccard 字符集相似度 */
    private fun similarity(s1: String, s2: String): Double {
        if (s1.isEmpty() || s2.isEmpty()) return 0.0
        if (s1 == s2) return 1.0
        val set1 = s1.toSet()
        val set2 = s2.toSet()
        val intersection = set1.intersect(set2).size
        val union = set1.union(set2).size
        return if (union == 0) 0.0 else intersection.toDouble() / union
    }

    private fun extractYear(date: String?): String? {
        if (date.isNullOrEmpty()) return null
        return Regex("""(\d{4})""").find(date)?.groupValues?.get(1)
    }

    private fun absOf(v: Int) = if (v < 0) -v else v
}
