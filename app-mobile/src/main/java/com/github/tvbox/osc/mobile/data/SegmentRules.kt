package com.github.tvbox.osc.mobile.data

import org.json.JSONObject
import kotlin.math.abs

internal data class Segment(val kind: String, val start: Long, val end: Long, val auto: Boolean = true) {
    val label get() = when (kind) {
        "intro" -> "片头"
        "recap" -> "回顾"
        "preview" -> "预告"
        else -> "片尾"
    }
}

internal fun segmentRules(first: JSONObject?, second: JSONObject?, duration: Long, movie: Boolean): List<Segment> {
    fun read(item: JSONObject?, kind: String): Segment? {
        val start = item?.optLong("start_ms", -1) ?: return null
        val end = if (kind == "credits" && item.isNull("end_ms")) duration else item.optLong("end_ms", -1)
        return if (start >= 0 && end in (start + 1)..duration && start < duration) Segment(kind, start, end) else null
    }
    val bonus = second?.optJSONObject("post_credits")?.optLong("start_ms", -1) ?: -1
    val result = mutableListOf<Segment>()
    for (kind in listOf("intro", "recap", "preview", "credits")) {
        val array = first?.optJSONArray(kind)
        val primary = (0 until (array?.length() ?: 0)).mapNotNull { read(array?.optJSONObject(it), kind) }
        val key = if (kind == "credits") "outro" else kind
        val other = read(second?.optJSONObject(key), kind)
        val matches = primary.filter { other != null && it.start < other.end && other.start < it.end }
        if (other != null && primary.isNotEmpty() && matches.isEmpty()) continue
        for (part in primary.ifEmpty { listOfNotNull(other) }) {
            val paired = other != null && matches.singleOrNull() == part
            val start = if (paired) maxOf(part.start, other.start) else part.start
            val end = if (paired) minOf(part.end, other.end) else part.end
            val consistent = primary.isEmpty() || other == null || (paired &&
                abs(part.start - other.start) <= 2000 && abs(part.end - other.end) <= 2000)
            val auto = consistent && second?.optBoolean("no_$key") != true &&
                (kind != "intro" || (!movie && end - start in 5000..180000))
            result += when {
                kind != "credits" -> Segment(kind, start, end, auto)
                bonus in (start + 1) until duration -> Segment("bonus", start, minOf(end, bonus), auto)
                end < duration - 2000 -> Segment("credits", start, end, auto)
                !movie && bonus < 0 -> Segment("next", start, end, auto)
                movie -> Segment("credits", start, end, false)
                else -> continue
            }
        }
    }
    val priority = listOf("recap", "intro", "preview", "credits", "bonus", "next")
    return result.distinct().sortedWith(compareBy<Segment> { it.start }.thenBy { priority.indexOf(it.kind) })
}
