package com.github.tvbox.osc.mobile.ui.tmdb

import com.github.tvbox.osc.bean.VodInfo
import com.github.tvbox.osc.mobile.data.PlaySource

/** One explicit history tap. The route keeps it consumed across recomposition and navigation back from a season. */
internal class HistoryResume(val historyApi: String, info: VodInfo) {
    val positionMs = info.playPosition.coerceAtLeast(0L)
    var consumed = false
    val flag = info.playFlag
    val index = info.playIndex
    private val reversed = info.reverseSort
    private val episodeName = info.watchedEpisodeName.orEmpty().ifBlank { info.playNote.orEmpty() }.trim()

    fun target(sources: List<PlaySource>): Pair<Int, Int>? {
        val line = if (flag.isNullOrBlank() && sources.size == 1) 0 else sources.indexOfFirst { it.flag == flag }
        val episodes = sources.getOrNull(line)?.episodes ?: return null
        val originalIndex = if (reversed) episodes.lastIndex - index else index
        if (originalIndex in episodes.indices && (episodeName.isEmpty() || episodes[originalIndex].name.trim() == episodeName)) {
            return line to originalIndex
        }
        // Source order may have changed. Only a unique original episode name identifies the same stream.
        if (episodeName.isEmpty()) return null
        val byName = episodes.indices.singleOrNull { episodes[it].name.trim() == episodeName } ?: return null
        return line to byName
    }
}
