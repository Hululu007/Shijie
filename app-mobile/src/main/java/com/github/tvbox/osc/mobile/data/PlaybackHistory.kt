package com.github.tvbox.osc.mobile.data

import com.github.tvbox.osc.bean.Movie
import com.github.tvbox.osc.bean.VodInfo

/** Keep the displayed identity when a source's detail response only contains episode URLs. */
internal fun playbackHistoryInfo(
    video: Movie.Video,
    sourceKey: String,
    fallbackId: String,
    fallbackName: String,
    fallbackPic: String,
): VodInfo = VodInfo().apply {
    setVideo(video)
    this.sourceKey = sourceKey
    id = id.orEmpty().ifBlank { fallbackId }
    name = name.orEmpty().ifBlank { fallbackName }
    pic = pic.orEmpty().ifBlank { fallbackPic }
}

internal fun VodInfo.recordEpisode(source: PlaySource, index: Int) {
    playFlag = source.flag
    playIndex = index
    watchedEpisodeName = source.episodes.getOrNull(index)?.name.orEmpty()
    watchedEpisodeIndex = index
    watchedEpisodeCount = source.episodes.size
    playNote = watchedEpisodeName
}
