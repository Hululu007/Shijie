package com.github.tvbox.osc.mobile.ext.zhuiju.data

import android.util.Log
import com.github.tvbox.osc.mobile.ext.zhuiju.settings.ServiceConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** 追更服务返回的候选剧集（PeekPro ZhuijuCandidate） */
data class ZhuijuCandidate(
    val id: String,
    val name: String,
    val poster: String = "",
    val year: String = "",
    val isMovie: Boolean? = null,
    val score: Double = 0.0,
) {
    companion object {
        fun fromJson(json: JSONObject): ZhuijuCandidate = ZhuijuCandidate(
            id = json.optString("id"),
            name = json.optString("name"),
            poster = json.optString("poster"),
            year = json.optString("year"),
            isMovie = if (json.has("isMovie") && !json.isNull("isMovie")) json.getBoolean("isMovie") else null,
            score = json.optDouble("score", 0.0),
        )
    }
}

/** 搜索匹配结果，服务端已经打好分 */
data class ZhuijuSearchResult(
    val matched: ZhuijuCandidate?,
    val candidates: List<ZhuijuCandidate>,
) {
    companion object {
        fun fromJson(json: JSONObject): ZhuijuSearchResult = ZhuijuSearchResult(
            matched = json.optJSONObject("matched")?.let { ZhuijuCandidate.fromJson(it) },
            candidates = json.optJSONArray("candidates")
                ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(ZhuijuCandidate::fromJson) } }
                .orEmpty(),
        )
    }
}

/** 播出平台 */
data class ZhuijuPlatform(val name: String, val logo: String = "") {
    fun toJson(): JSONObject = JSONObject().put("name", name).put("logo", logo)

    companion object {
        fun fromJson(json: JSONObject) = ZhuijuPlatform(json.optString("name"), json.optString("logo"))
    }
}

/** 一期更新 */
data class ZhuijuUpcoming(
    val date: String,
    val weekday: String = "",
    val daysUntil: Int? = null,
    val episodes: List<Int> = emptyList(),
) {
    /** 第163集 / 第163-164集 */
    val episodeText: String
        get() {
            if (episodes.isEmpty()) return ""
            if (episodes.size == 1) return "第${episodes.first()}集"
            val sorted = episodes.sorted()
            return if (sorted.last() - sorted.first() == sorted.size - 1) {
                "第${sorted.first()}-${sorted.last()}集"
            } else {
                sorted.joinToString("、") { "第${it}集" }
            }
        }

    /** 今天更新 / 明天更新 / 还有5天 */
    val countdownText: String
        get() = when {
            daysUntil == null -> ""
            daysUntil <= 0 -> "今天更新"
            daysUntil == 1 -> "明天更新"
            else -> "还有${daysUntil}天"
        }

    /** 10月19日 */
    val dateText: String
        get() {
            val match = Regex("""^(\d{4})-(\d{2})-(\d{2})$""").find(date) ?: return date
            val month = match.groupValues[2].toIntOrNull() ?: 0
            val day = match.groupValues[3].toIntOrNull() ?: 0
            return "${month}月${day}日"
        }

    fun toJson(): JSONObject = JSONObject()
        .put("date", date)
        .put("weekday", weekday)
        .put("daysUntil", daysUntil ?: JSONObject.NULL)
        .put("episodes", JSONArray(episodes))

    companion object {
        fun fromJson(json: JSONObject) = ZhuijuUpcoming(
            date = json.optString("date"),
            weekday = json.optString("weekday"),
            daysUntil = if (json.has("daysUntil") && !json.isNull("daysUntil")) json.getInt("daysUntil") else null,
            episodes = json.optJSONArray("episodes")
                ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optInt(it).takeIf { v -> v > 0 } } }
                .orEmpty(),
        )
    }
}

/** 一部剧的追更信息 */
data class ZhuijuCalendar(
    val id: String,
    val name: String,
    val poster: String = "",
    val chinaTime: String = "",
    val area: String = "",
    val firstAirDate: String = "",
    val today: String = "",
    val genres: List<String> = emptyList(),
    val platforms: List<ZhuijuPlatform> = emptyList(),
    val upcoming: List<ZhuijuUpcoming> = emptyList(),
    val upcomingTotal: Int? = null,
) {
    val next: ZhuijuUpcoming? get() = upcoming.firstOrNull()

    val airsToday: Boolean get() = next?.let { (it.daysUntil ?: 99) <= 0 } == true

    val year: String get() = Regex("""(\d{4})""").find(firstAirDate)?.groupValues?.get(1).orEmpty()

    companion object {
        fun fromJson(json: JSONObject): ZhuijuCalendar {
            val total = json.optInt("upcomingTotal", -1)
            return ZhuijuCalendar(
                id = json.optString("id"),
                name = json.optString("name"),
                poster = json.optString("poster"),
                chinaTime = json.optString("chinaTime"),
                area = json.optString("area"),
                firstAirDate = json.optString("firstAirDate"),
                today = json.optString("today"),
                genres = json.optJSONArray("genres")?.let { arr -> (0 until arr.length()).map { arr.optString(it) } }.orEmpty(),
                platforms = json.optJSONArray("platforms")
                    ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(ZhuijuPlatform::fromJson) } }
                    .orEmpty(),
                upcoming = json.optJSONArray("upcoming")
                    ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(ZhuijuUpcoming::fromJson) } }
                    .orEmpty(),
                upcomingTotal = if (total >= 0) total else null,
            )
        }
    }
}

/** 把源站标题清成适合搜索的名字（PeekPro zhuijuCleanTitle） */
fun zhuijuCleanTitle(raw: String): String {
    val source = raw.trim()
    if (source.isEmpty()) return source
    var text = source.replace(Regex("""[\[\(（【][^\]\)）】]*[\]\)）】]"""), " ")
    text = text.replace(
        Regex(
            """(全\d+集|更新至?\d+集?|共\d+集|完结|连载中|第[一二三四五六七八九十\d]+季|""" +
                """HD|BD|4K|1080P|720P|2160P|国语|粤语|中字|中英|双语|高清|超清|蓝光|未删减)""",
            RegexOption.IGNORE_CASE,
        ),
        " ",
    )
    text = text.replace(Regex("""[·\-—_:：|/]+$"""), " ")
    text = text.replace(Regex("""\s+"""), " ").trim()
    return text.ifEmpty { source }
}

/** 追更服务客户端，地址来自设置页高级配置（PeekPro 后台下发的 zhuiju_service_base） */
object ZhuijuCalendarService {

    private const val TAG = "Zhuiju"
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    val available: Boolean get() = ServiceConfig.zhuijuBase.isNotEmpty()

    /** base 里可能带 ?key=xxx，这里统一并进查询串（PeekPro _endpoint） */
    private fun endpoint(path: String, query: Map<String, String>): String {
        val raw = ServiceConfig.zhuijuBase
        val queryPart = query.entries.joinToString("&") { (k, v) ->
            "${java.net.URLEncoder.encode(k, "UTF-8")}=${java.net.URLEncoder.encode(v, "UTF-8")}"
        }
        val base = raw.trimEnd('/')
        return if (raw.contains('?')) "$base&$queryPart" else "$base$path?$queryPart"
    }

    private suspend fun getJson(path: String, query: Map<String, String>): JSONObject? =
        withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(endpoint(path, query)).get().build()
                client.newCall(request).execute().use { response ->
                    val body = response.body()?.string().orEmpty()
                    if (!response.isSuccessful) {
                        Log.w(TAG, "$path 返回异常: HTTP ${response.code()}")
                        return@use null
                    }
                    val data = JSONObject(body)
                    if (data.optBoolean("ok", false)) data else null
                }
            } catch (e: Exception) {
                Log.w(TAG, "$path 请求失败: ${e.message}")
                null
            }
        }

    /** 按标题搜索并匹配，服务端已经打好分 */
    suspend fun search(keyword: String, year: String? = null, isMovie: Boolean? = null, limit: Int = 8): ZhuijuSearchResult? {
        val text = keyword.trim()
        if (text.isEmpty()) return null
        val query = buildMap {
            put("wd", text)
            if (!year.isNullOrBlank()) put("year", year.trim())
            if (isMovie != null) put("isMovie", if (isMovie) "1" else "0")
            put("limit", "$limit")
        }
        val data = getJson("/search", query) ?: return null
        return ZhuijuSearchResult.fromJson(data)
    }

    /** 取播出日历 */
    suspend fun calendar(id: String, isMovie: Boolean = false, limit: Int = 12): ZhuijuCalendar? {
        val text = id.trim()
        if (text.isEmpty()) return null
        val data = getJson(
            "/calendar",
            mapOf("id" to text, "isMovie" to if (isMovie) "1" else "0", "limit" to "$limit"),
        ) ?: return null
        return ZhuijuCalendar.fromJson(data)
    }

    /** 探活，用于设置页测试地址 */
    suspend fun ping(): Boolean {
        if (!available) return false
        return withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(endpoint("/health", emptyMap())).get().build()
                client.newCall(request).execute().use { response ->
                    response.isSuccessful && JSONObject(response.body()?.string().orEmpty()).optBoolean("ok", false)
                }
            } catch (e: Exception) {
                Log.w(TAG, "探活失败: ${e.message}")
                false
            }
        }
    }
}
