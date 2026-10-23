package com.github.tvbox.osc.mobile.data

/** 一集 */
data class Episode(val name: String, val url: String)

/** 一条播放线路（对应接口里的 vod_play_from） */
data class PlaySource(val flag: String, val episodes: List<Episode>)

/** 详情页要展示的影片信息 */
data class DetailInfo(
    val id: String,
    val tid: String,
    val name: String,
    val pic: String,
    val year: Int,
    val area: String,
    val type: String,
    val remarks: String,
    val actor: String,
    val director: String,
    val content: String,
    val sourceKey: String,
    val sourceName: String,
)

/** 解析好的播放地址，交给播放页 */
data class PlayRequest(
    val title: String,
    val url: String,
    val headers: Map<String, String>,
    /** 弹幕地址或已经拉下来的弹幕内容 */
    var danmaku: String = "",
    /** 外挂字幕地址 */
    var subtitle: String = "",
)

/** 详情页状态 */
data class DetailUiState(
    val phase: LoadPhase = LoadPhase.Loading,
    val message: String = "",
    val info: DetailInfo? = null,
    val sources: List<PlaySource> = emptyList(),
    val sourceIndex: Int = 0,
    val episodeIndex: Int = -1,
    val reversed: Boolean = false,
    val episodeGrid: Boolean = true,
    val summaryExpanded: Boolean = false,
    val detailLoading: Boolean = false,
    val resolving: Boolean = false,
    /** 内嵌播放框里正在播的地址 */
    val inlinePlay: PlayRequest? = null,
    val recommend: List<VodItem> = emptyList(),
    val recommendLoading: Boolean = false,
    val recommendMessage: String = "",
    val searchKeyword: String = "",
    val searchResults: List<VodItem> = emptyList(),
    val searchLoading: Boolean = false,
    val searchMessage: String = "",
) {
    val currentSource: PlaySource? get() = sources.getOrNull(sourceIndex)

    val currentEpisode: Episode? get() = currentSource?.episodes?.getOrNull(episodeIndex)

    /** 倒序只影响展示顺序，返回的是原始下标 */
    val visibleEpisodes: List<Pair<Int, Episode>>
        get() {
            val list = currentSource?.episodes.orEmpty()
            val indexed = list.mapIndexed { index, episode -> index to episode }
            return if (reversed) indexed.reversed() else indexed
        }
}
