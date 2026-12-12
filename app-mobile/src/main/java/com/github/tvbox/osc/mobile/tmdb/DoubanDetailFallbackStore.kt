package com.github.tvbox.osc.mobile.tmdb

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * 豆瓣未匹配到 TMDB 时的原生详情页数据桥：
 * 通过负数合成 ID（绝对值取豆瓣 subjectId）直接走 Koreplay 原生 TmdbDetailScreen，
 * 界面样式、播放按钮、追更与剧评面板 100% 统一，仅内部数据改由本地 DoubanLocal 填充。
 */
data class DoubanFallbackSeed(
    val doubanId: String,
    val type: String,
    val title: String,
    val year: String,
    val poster: String,
    val rating: Double?,
    val intro: String,
    val genres: List<String>,
    val episodesInfo: String,
)

object DoubanDetailFallbackStore {

    private val map = ConcurrentHashMap<Int, DoubanFallbackSeed>()

    fun register(seed: DoubanFallbackSeed): Int {
        val numeric = seed.doubanId.toLongOrNull() ?: seed.doubanId.hashCode().toLong()
        val positive = (abs(numeric) % 2_000_000_000L).toInt().coerceAtLeast(1)
        val syntheticId = -positive
        map[syntheticId] = seed
        return syntheticId
    }

    fun get(syntheticId: Int): DoubanFallbackSeed? = if (syntheticId < 0) map[syntheticId] else null
}
