package com.github.tvbox.osc.mobile.ext.zhuiju.data

import android.util.Log
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

/** 站源快照，够重新打开这部剧（PeekPro ZhuijuSourceSnapshot 的移动端精简版） */
data class ZhuijuSourceSnapshot(
    val sourceName: String? = null,
    val sourceKey: String? = null,
) {
    fun toJson(): JSONObject {
        val obj = JSONObject()
        sourceName?.let { obj.put("sourceName", it) }
        sourceKey?.let { obj.put("sourceKey", it) }
        return obj
    }

    companion object {
        fun fromJson(json: JSONObject) = ZhuijuSourceSnapshot(
            sourceName = json.optString("sourceName").takeIf { it.isNotEmpty() },
            sourceKey = json.optString("sourceKey").takeIf { it.isNotEmpty() },
        )
    }
}

/** 追更自己维护的播放记录 */
data class ZhuijuPlayRecord(
    val vodId: String,
    val vodName: String,
    val vodPic: String = "",
    val episodeName: String? = null,
    val episodeIndex: Int? = null,
    val playPosition: Long? = null,
    val totalDuration: Long? = null,
    val source: ZhuijuSourceSnapshot = ZhuijuSourceSnapshot(),
    val playedAt: Long,
) {
    /** 0~1，没进度时为 null */
    val progress: Double?
        get() {
            val position = playPosition ?: return null
            val duration = totalDuration ?: return null
            if (duration <= 0) return null
            return (position.toDouble() / duration).coerceIn(0.0, 1.0)
        }

    val episodeText: String
        get() = when {
            !episodeName.isNullOrEmpty() -> episodeName!!
            episodeIndex != null -> "第${episodeIndex!! + 1}集"
            else -> ""
        }

    fun toJson(): JSONObject {
        val obj = JSONObject()
            .put("vodId", vodId)
            .put("vodName", vodName)
            .put("vodPic", vodPic)
        episodeName?.let { obj.put("episodeName", it) }
        episodeIndex?.let { obj.put("episodeIndex", it) }
        playPosition?.let { obj.put("playPosition", it) }
        totalDuration?.let { obj.put("totalDuration", it) }
        obj.put("source", source.toJson())
        obj.put("playedAt", playedAt)
        return obj
    }

    companion object {
        fun fromJson(json: JSONObject): ZhuijuPlayRecord {
            val playedAt = json.optLong("playedAt", 0L)
            fun longOf(name: String): Long? =
                if (json.has(name) && !json.isNull(name)) json.getLong(name) else null
            return ZhuijuPlayRecord(
                vodId = json.optString("vodId"),
                vodName = json.optString("vodName"),
                vodPic = json.optString("vodPic"),
                episodeName = json.optString("episodeName").takeIf { it.isNotEmpty() },
                episodeIndex = if (json.has("episodeIndex") && !json.isNull("episodeIndex")) json.getInt("episodeIndex") else null,
                playPosition = longOf("playPosition"),
                totalDuration = longOf("totalDuration"),
                source = json.optJSONObject("source")?.let(ZhuijuSourceSnapshot::fromJson) ?: ZhuijuSourceSnapshot(),
                playedAt = if (playedAt > 0) playedAt else System.currentTimeMillis(),
            )
        }
    }
}

/** 这部剧在某个站源里的绑定 */
data class ZhuijuBinding(
    val sourceKey: String,
    val vodId: String,
    val vodName: String = "",
    val source: ZhuijuSourceSnapshot = ZhuijuSourceSnapshot(),
    val lastSeenAt: Long,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("sourceKey", sourceKey)
        .put("vodId", vodId)
        .put("vodName", vodName)
        .put("source", source.toJson())
        .put("lastSeenAt", lastSeenAt)

    companion object {
        fun fromJson(json: JSONObject) = ZhuijuBinding(
            sourceKey = json.optString("sourceKey"),
            vodId = json.optString("vodId"),
            vodName = json.optString("vodName"),
            source = json.optJSONObject("source")?.let(ZhuijuSourceSnapshot::fromJson) ?: ZhuijuSourceSnapshot(),
            lastSeenAt = json.optLong("lastSeenAt", 0L),
        )
    }
}

/** 追更条目：按内容身份保存，站源只是绑定（PeekPro ZhuijuFollow） */
data class ZhuijuFollow(
    val key: String,
    val title: String,
    val year: String = "",
    val poster: String = "",
    val tmdbId: String? = null,
    val zhuijuId: String? = null,
    val isMovie: Boolean = false,
    val area: String = "",
    val genres: String = "",
    val chinaTime: String = "",
    val platforms: List<ZhuijuPlatform> = emptyList(),
    val upcoming: List<ZhuijuUpcoming> = emptyList(),
    val calendarFetchedAt: Long? = null,
    val addedAt: Long,
    val updatedAt: Long,
    val lastPlay: ZhuijuPlayRecord? = null,
    val bindings: List<ZhuijuBinding> = emptyList(),
) {
    val next: ZhuijuUpcoming? get() = upcoming.firstOrNull()
    val hasSchedule: Boolean get() = upcoming.isNotEmpty()

    fun copyWith(
        title: String? = null,
        year: String? = null,
        poster: String? = null,
        tmdbId: String? = null,
        zhuijuId: String? = null,
        isMovie: Boolean? = null,
        area: String? = null,
        genres: String? = null,
        chinaTime: String? = null,
        platforms: List<ZhuijuPlatform>? = null,
        upcoming: List<ZhuijuUpcoming>? = null,
        calendarFetchedAt: Long? = null,
        updatedAt: Long? = null,
        lastPlay: ZhuijuPlayRecord? = null,
        bindings: List<ZhuijuBinding>? = null,
    ): ZhuijuFollow = ZhuijuFollow(
        key = key,
        title = title ?: this.title,
        year = year ?: this.year,
        poster = poster ?: this.poster,
        tmdbId = tmdbId ?: this.tmdbId,
        zhuijuId = zhuijuId ?: this.zhuijuId,
        isMovie = isMovie ?: this.isMovie,
        area = area ?: this.area,
        genres = genres ?: this.genres,
        chinaTime = chinaTime ?: this.chinaTime,
        platforms = platforms ?: this.platforms,
        upcoming = upcoming ?: this.upcoming,
        calendarFetchedAt = calendarFetchedAt ?: this.calendarFetchedAt,
        addedAt = addedAt,
        updatedAt = updatedAt ?: this.updatedAt,
        lastPlay = lastPlay ?: this.lastPlay,
        bindings = bindings ?: this.bindings,
    )

    fun toJson(): JSONObject {
        val obj = JSONObject()
            .put("key", key)
            .put("title", title)
            .put("year", year)
            .put("poster", poster)
        tmdbId?.let { obj.put("tmdbId", it) }
        zhuijuId?.let { obj.put("zhuijuId", it) }
        obj.put("isMovie", isMovie)
            .put("area", area)
            .put("genres", genres)
            .put("chinaTime", chinaTime)
        obj.put("platforms", JSONArray().apply { platforms.forEach { put(it.toJson()) } })
        obj.put("upcoming", JSONArray().apply { upcoming.forEach { put(it.toJson()) } })
        calendarFetchedAt?.let { obj.put("calendarFetchedAt", it) }
        obj.put("addedAt", addedAt).put("updatedAt", updatedAt)
        lastPlay?.let { obj.put("lastPlay", it.toJson()) }
        obj.put("bindings", JSONArray().apply { bindings.forEach { put(it.toJson()) } })
        return obj
    }

    companion object {
        fun fromJson(json: JSONObject): ZhuijuFollow {
            val addedAt = json.optLong("addedAt", 0L)
            val updatedAt = json.optLong("updatedAt", 0L)
            return ZhuijuFollow(
                key = json.optString("key"),
                title = json.optString("title"),
                year = json.optString("year"),
                poster = json.optString("poster"),
                tmdbId = json.optString("tmdbId").takeIf { it.isNotEmpty() },
                zhuijuId = json.optString("zhuijuId").takeIf { it.isNotEmpty() },
                isMovie = json.optBoolean("isMovie", false),
                area = json.optString("area"),
                genres = json.optString("genres"),
                chinaTime = json.optString("chinaTime"),
                platforms = json.optJSONArray("platforms")
                    ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(ZhuijuPlatform::fromJson) } }
                    .orEmpty(),
                upcoming = json.optJSONArray("upcoming")
                    ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(ZhuijuUpcoming::fromJson) } }
                    .orEmpty(),
                calendarFetchedAt = if (json.has("calendarFetchedAt") && !json.isNull("calendarFetchedAt")) {
                    json.getLong("calendarFetchedAt")
                } else null,
                addedAt = if (addedAt > 0) addedAt else System.currentTimeMillis(),
                updatedAt = if (updatedAt > 0) updatedAt else System.currentTimeMillis(),
                lastPlay = json.optJSONObject("lastPlay")?.let(ZhuijuPlayRecord::fromJson),
                bindings = json.optJSONArray("bindings")
                    ?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(ZhuijuBinding::fromJson) } }
                    .orEmpty(),
            )
        }
    }
}

/** 追更身份键：tmdb > 追更服务 id > 标题+年份（PeekPro zhuijuFollowKey） */
fun zhuijuFollowKey(tmdbId: String?, zhuijuId: String?, title: String, year: String?): String {
    val tmdb = tmdbId?.trim().orEmpty()
    if (tmdb.isNotEmpty()) return "tmdb:$tmdb"
    val zhuiju = zhuijuId?.trim().orEmpty()
    if (zhuiju.isNotEmpty()) return "zhuiju:$zhuiju"
    val name = zhuijuNormalizeTitle(title)
    val yearText = year?.trim().orEmpty()
    return if (yearText.isEmpty()) "title:$name" else "title:$name:$yearText"
}

/** 标题归一，用于身份比较 */
fun zhuijuNormalizeTitle(raw: String): String =
    zhuijuCleanTitle(raw).lowercase().replace(Regex("""[^0-9a-z一-龥]"""), "")

/** 追更列表，全局一份，不随接口配置切换（PeekPro ZhuijuFollowStore） */
object ZhuijuFollowStore {

    private const val TAG = "Zhuiju"
    private const val STORAGE_KEY = "zhuiju_follows"

    /** 列表变更通知，周历页监听它刷新 */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> get() = _revision

    fun all(): List<ZhuijuFollow> = try {
        val raw = Hawk.get(STORAGE_KEY, "[]")
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { obj ->
                runCatching { ZhuijuFollow.fromJson(obj) }.getOrNull()
            }
        }.filter { it.key.isNotEmpty() }
    } catch (e: Exception) {
        Log.w(TAG, "读取追更列表失败: ${e.message}")
        emptyList()
    }

    private fun saveAll(follows: List<ZhuijuFollow>) {
        try {
            val arr = JSONArray()
            follows.forEach { arr.put(it.toJson()) }
            Hawk.put(STORAGE_KEY, arr.toString())
            _revision.value = _revision.value + 1
        } catch (e: Exception) {
            Log.w(TAG, "保存追更列表失败: ${e.message}")
        }
    }

    fun byKey(key: String): ZhuijuFollow? = all().firstOrNull { it.key == key }

    /** 按身份或站源绑定找 */
    fun find(
        tmdbId: String? = null,
        zhuijuId: String? = null,
        title: String? = null,
        year: String? = null,
        sourceKey: String? = null,
        vodId: String? = null,
    ): ZhuijuFollow? {
        val key = zhuijuFollowKey(tmdbId, zhuijuId, title.orEmpty(), year)
        val list = all()
        list.firstOrNull { it.key == key }?.let { return it }
        if (!title.isNullOrBlank()) {
            val name = zhuijuNormalizeTitle(title)
            list.firstOrNull { zhuijuNormalizeTitle(it.title) == name }?.let { return it }
        }
        if (!vodId.isNullOrEmpty()) {
            val wanted = sourceKey?.trim().orEmpty()
            for (item in list) {
                for (binding in item.bindings) {
                    if (binding.vodId != vodId) continue
                    if (wanted.isEmpty() || binding.sourceKey == wanted) return item
                }
            }
        }
        return null
    }

    fun isFollowed(
        tmdbId: String? = null,
        zhuijuId: String? = null,
        title: String? = null,
        year: String? = null,
        sourceKey: String? = null,
        vodId: String? = null,
    ): Boolean = find(tmdbId, zhuijuId, title, year, sourceKey, vodId) != null

    /** 新增或按身份合并更新 */
    fun upsert(follow: ZhuijuFollow): ZhuijuFollow {
        val list = all().toMutableList()
        val now = System.currentTimeMillis()
        val next = follow.copy(updatedAt = now)
        val index = list.indexOfFirst { it.key == follow.key }
        if (index == -1) {
            list.add(0, next)
        } else {
            val old = list[index]
            list[index] = next.copy(
                calendarFetchedAt = next.calendarFetchedAt ?: old.calendarFetchedAt,
                lastPlay = next.lastPlay ?: old.lastPlay,
                bindings = next.bindings.ifEmpty { old.bindings },
                upcoming = next.upcoming.ifEmpty { old.upcoming },
            )
        }
        saveAll(list)
        return byKey(follow.key) ?: next
    }

    /** 就地改一条 */
    fun update(key: String, transform: (ZhuijuFollow) -> ZhuijuFollow) {
        val list = all().toMutableList()
        val index = list.indexOfFirst { it.key == key }
        if (index == -1) return
        list[index] = transform(list[index]).copy(updatedAt = System.currentTimeMillis())
        saveAll(list)
    }

    fun remove(key: String) {
        saveAll(all().filterNot { it.key == key })
    }

    /** 记一次播放：写入自己的进度快照，同时更新站源绑定 */
    fun recordPlay(key: String, record: ZhuijuPlayRecord) {
        update(key) { follow ->
            val sourceKey = record.source.sourceKey
            val bindings = follow.bindings.toMutableList()
            if (!sourceKey.isNullOrEmpty() && record.vodId.isNotEmpty()) {
                bindings.removeAll { it.sourceKey == sourceKey }
                bindings.add(
                    0,
                    ZhuijuBinding(
                        sourceKey = sourceKey,
                        vodId = record.vodId,
                        vodName = record.vodName,
                        source = record.source,
                        lastSeenAt = record.playedAt,
                    ),
                )
            }
            follow.copy(lastPlay = record, bindings = bindings)
        }
    }
}

/** 周历里的一条更新 */
data class ZhuijuWeekEntry(val follow: ZhuijuFollow, val upcoming: ZhuijuUpcoming)

/** 周历的一天 */
data class ZhuijuWeekDay(val date: Calendar, val entries: List<ZhuijuWeekEntry>) {
    val dateKey: String
        get() = String.format(
            Locale.US,
            "%04d-%02d-%02d",
            date.get(Calendar.YEAR),
            date.get(Calendar.MONTH) + 1,
            date.get(Calendar.DAY_OF_MONTH),
        )

    val weekdayLabel: String
        get() = listOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")[date.get(Calendar.DAY_OF_WEEK) - 1]

    val monthDayText: String
        get() = "${date.get(Calendar.MONTH) + 1}月${date.get(Calendar.DAY_OF_MONTH)}日"

    fun isSameDay(other: Calendar): Boolean =
        date.get(Calendar.YEAR) == other.get(Calendar.YEAR) &&
            date.get(Calendar.MONTH) == other.get(Calendar.MONTH) &&
            date.get(Calendar.DAY_OF_MONTH) == other.get(Calendar.DAY_OF_MONTH)

    /** 今天 / 明天 / 还有N天 */
    fun relativeLabel(today: Calendar): String {
        fun midnight(c: Calendar): Long = (c.clone() as Calendar).run {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            timeInMillis
        }
        val days = ((midnight(date) - midnight(today)) / 86400000L).toInt()
        return when {
            days == 0 -> "今天"
            days == 1 -> "明天"
            days == -1 -> "昨天"
            days > 0 -> "还有${days}天"
            else -> "${-days}天前"
        }
    }
}

/** 一周的更新 */
data class ZhuijuWeek(val start: Calendar, val days: List<ZhuijuWeekDay>) {
    val isEmpty: Boolean get() = days.all { it.entries.isEmpty() }
    val entryCount: Int get() = days.sumOf { it.entries.size }
    val rangeText: String
        get() {
            val last = days.last().date
            return "${start.get(Calendar.MONTH) + 1}月${start.get(Calendar.DAY_OF_MONTH)}日 - " +
                "${last.get(Calendar.MONTH) + 1}月${last.get(Calendar.DAY_OF_MONTH)}日"
        }
}

/** 该日期所在周的周一 */
fun zhuijuWeekStart(date: Calendar): Calendar {
    val day = (date.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    // Calendar.DAY_OF_WEEK 周日=1 … 周六=7，换算成周一为起点
    val backtrack = (day.get(Calendar.DAY_OF_WEEK) + 5) % 7
    day.add(Calendar.DAY_OF_MONTH, -backtrack)
    return day
}

/** 把追更排期摊进一周（PeekPro buildZhuijuWeek） */
fun buildZhuijuWeek(follows: List<ZhuijuFollow>, weekStart: Calendar): ZhuijuWeek {
    val days = mutableListOf<ZhuijuWeekDay>()
    for (i in 0 until 7) {
        val date = (weekStart.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, i) }
        val key = String.format(
            Locale.US,
            "%04d-%02d-%02d",
            date.get(Calendar.YEAR),
            date.get(Calendar.MONTH) + 1,
            date.get(Calendar.DAY_OF_MONTH),
        )
        val entries = mutableListOf<ZhuijuWeekEntry>()
        for (follow in follows) {
            for (item in follow.upcoming) {
                if (item.date == key) entries.add(ZhuijuWeekEntry(follow, item))
            }
        }
        entries.sortWith { a, b ->
            val left = a.follow.chinaTime
            val right = b.follow.chinaTime
            when {
                left != right && left.isEmpty() -> 1
                left != right && right.isEmpty() -> -1
                left != right -> left.compareTo(right)
                else -> a.follow.title.compareTo(b.follow.title)
            }
        }
        days.add(ZhuijuWeekDay(date, entries))
    }
    return ZhuijuWeek(weekStart, days)
}

/** 没有任何排期的追更（新剧/未定档） */
fun zhuijuFollowsWithoutSchedule(follows: List<ZhuijuFollow>): List<ZhuijuFollow> = follows.filterNot { it.hasSchedule }

/** 用户确认过的追更匹配，key 为 sourceKey:vodId（PeekPro ZhuijuMatchStore） */
object ZhuijuMatchStore {

    private const val STORAGE_KEY = "zhuiju_saved_matches"

    private fun readAll(): MutableMap<String, JSONObject> = try {
        val obj = JSONObject(Hawk.get(STORAGE_KEY, "{}"))
        val map = mutableMapOf<String, JSONObject>()
        obj.keys().forEach { key -> obj.optJSONObject(key)?.let { map[key] = it } }
        map
    } catch (e: Exception) {
        mutableMapOf()
    }

    private fun writeAll(all: Map<String, JSONObject>) {
        val obj = JSONObject()
        all.forEach { (key, value) -> obj.put(key, value) }
        Hawk.put(STORAGE_KEY, obj.toString())
    }

    private fun keyOf(sourceKey: String?, vodId: String) = "${sourceKey ?: "default"}:$vodId"

    fun get(sourceKey: String?, vodId: String): ZhuijuCandidate? {
        if (vodId.isEmpty()) return null
        val raw = readAll()[keyOf(sourceKey, vodId)] ?: return null
        return runCatching {
            ZhuijuCandidate(
                id = raw.optString("showId"),
                name = raw.optString("name"),
                poster = raw.optString("poster"),
                year = raw.optString("year"),
                isMovie = raw.optBoolean("isMovie", false),
                score = 0.0,
            )
        }.getOrNull()?.takeIf { it.id.isNotEmpty() }
    }

    fun save(sourceKey: String?, vodId: String, show: ZhuijuCandidate) {
        if (vodId.isEmpty() || show.id.isEmpty()) return
        val all = readAll()
        all[keyOf(sourceKey, vodId)] = JSONObject()
            .put("showId", show.id)
            .put("name", show.name)
            .put("poster", show.poster)
            .put("year", show.year)
            .put("isMovie", show.isMovie ?: false)
            .put("savedAt", System.currentTimeMillis())
        writeAll(all)
    }
}
