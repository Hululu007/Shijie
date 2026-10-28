package com.github.tvbox.osc.mobile.data.live

import com.google.gson.JsonObject
import java.util.Calendar
import java.util.Date

/** 频道快照：从 core 的 LiveChannelItem 拷出来的不可变副本，Compose 侧只读它 */
data class LiveChannel(
    val name: String,
    val number: Int,
    val logo: String,
    val urls: List<String>,
    val lineNames: List<String>,
    val headers: Map<String, String>,
    val format: String,
    val catchup: JsonObject?,
    val parse: Int,
) {
    val numberLabel: String get() = if (number > 0) number.toString().padStart(3, '0') else ""
}

data class LiveGroup(
    val name: String,
    val password: String,
    val channels: List<LiveChannel>,
) {
    val locked: Boolean get() = password.isNotEmpty()
}

/** 节目单条目（时间线、回看拼地址共用） */
data class LiveEpgProgram(
    val title: String,
    val start: Date,
    val stop: Date,
) {
    fun isCurrent(now: Date = Date()): Boolean = !start.after(now) && stop.after(now)
    fun isUpcoming(now: Date = Date()): Boolean = start.after(now)

    /** 当前节目已播比例，0~1 */
    fun progress(now: Date = Date()): Float {
        val total = (stop.time - start.time).coerceAtLeast(1L)
        return ((now.time - start.time).toFloat() / total).coerceIn(0f, 1f)
    }

    fun timeRange(): String = "${clock(start)}-${clock(stop)}"

    companion object {
        fun clock(value: Date): String {
            val cal = Calendar.getInstance().apply { time = value }
            val now = Calendar.getInstance()
            val hm = "%02d:%02d".format(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
            val sameDay = cal.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
                cal.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
            return if (sameDay) hm else "%02d-%02d %s".format(cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH), hm)
        }
    }
}

/** 一次起播指令：token 变化即重新起播 */
data class LivePlayback(
    val token: Int,
    val url: String,
    val headers: Map<String, String>,
    val title: String,
    val replay: Boolean,
    /** TV 端 switchLivePlayerAndReplay：换一次解码内核重播同一地址 */
    val switchDecoder: Boolean = false,
)

/** 用户添加的直播配置（PeekPro T4IptvConfig） */
data class LiveConfigEntry(
    val id: String,
    val name: String,
    val url: String,
    val ua: String = "",
    val epg: String = "",
    val logo: String = "",
    /** 保存时探测出的格式：JSON / M3U / TXT */
    val formatHint: String = "",
    /** JSON 根配置里 lives[] 的子配置名 */
    val variants: List<String> = emptyList(),
) {
    val isLocal: Boolean get() = !url.startsWith("http://") && !url.startsWith("https://")
    val sourceTag: String get() = if (isLocal) "本地源" else "在线源"
    val formatTag: String
        get() {
            if (formatHint.isNotBlank()) return formatHint
            val path = url.substringBefore('#').substringBefore('?').lowercase()
            return when {
                path.endsWith(".m3u") || path.endsWith(".m3u8") -> "M3U"
                path.endsWith(".txt") -> "TXT"
                path.endsWith(".json") -> "JSON"
                else -> "AUTO"
            }
        }
}
