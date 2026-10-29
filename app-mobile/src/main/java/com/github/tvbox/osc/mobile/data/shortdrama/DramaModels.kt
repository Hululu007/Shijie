package com.github.tvbox.osc.mobile.data.shortdrama

import org.json.JSONObject

data class DramaItem(
    val id: String = "", val name: String = "", val pic: String = "",
    val remarks: String = "", val content: String = "", val tag: String = "",
    val sourceKey: String = "", val year: String = "", val type: String = "",
    val actor: String = "", val director: String = "", val action: String = "",
) {
    val isFolder: Boolean get() = tag == "folder" || tag == "cover"
}

data class DramaCategory(val id: String, val name: String)
data class DramaFilterOption(val name: String, val value: String)
data class DramaFilter(val key: String, val name: String, val options: List<DramaFilterOption>, val initial: String = "")
data class DramaHome(
    val categories: List<DramaCategory> = emptyList(),
    val filters: Map<String, List<DramaFilter>> = emptyMap(),
    val items: List<DramaItem> = emptyList(),
)
data class DramaPage(val items: List<DramaItem>, val page: Int = 1, val pageCount: Int = 1, val total: Int = 0)
data class DramaEpisode(val name: String, val url: String)
data class DramaPlaySource(val name: String, val episodes: List<DramaEpisode>, val flag: String = name)
data class DramaDetail(val item: DramaItem, val sources: List<DramaPlaySource>, val info: JSONObject? = null)
data class DramaQuality(val name: String, val url: String, val headers: Map<String, String> = emptyMap())
data class DramaPlay(
    val url: String, val headers: Map<String, String> = emptyMap(), val danmaku: String = "",
    val qualities: List<DramaQuality> = emptyList(), val quality: String = "",
)
data class DramaProgress(
    val item: DramaItem, val sourceIndex: Int = 0, val episodeIndex: Int = 0,
    val episodeName: String = "", val positionMs: Long = 0, val durationMs: Long = 0,
    val updatedAt: Long = System.currentTimeMillis(), val historyType: Int = 1,
)
