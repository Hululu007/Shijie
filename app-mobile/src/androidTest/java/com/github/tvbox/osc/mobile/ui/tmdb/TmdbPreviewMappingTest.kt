package com.github.tvbox.osc.mobile.ui.tmdb

import com.github.tvbox.osc.mobile.data.Episode
import com.github.tvbox.osc.mobile.data.PlaySource
import com.github.tvbox.osc.mobile.data.inlinePlayerEpisodeMetadata
import com.github.tvbox.osc.mobile.data.previewEpisodeIndices
import com.github.tvbox.osc.mobile.tmdb.TmdbEpisodeDetail
import com.github.tvbox.osc.mobile.tmdb.TmdbSeasonDetail
import com.github.tvbox.osc.mobile.tmdb.TmdbSeasonSummary
import com.github.tvbox.osc.mobile.tmdb.TmdbResponseCache
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TmdbPreviewMappingTest {
    private val seasons = listOf(1, 2).map { TmdbSeasonSummary(it, "第${it}季", null, null, it, null, 3) }

    private fun season(number: Int) = TmdbSeasonDetail(number, null, null, null, number, null,
        listOf("开场", "重逢", "结局").mapIndexed { index, name -> TmdbEpisodeDetail.fromJson(
            JSONObject().put("name", name).put("season_number", number).put("episode_number", index + 1)
        ) })

    private fun line(vararg names: String, flag: String = "蓝光") = PlaySource(flag, names.mapIndexed { index, name -> Episode(name, "url-$index") })

    @Test fun sameNumbersInDifferentSeasonsAndReversedGlobalNumbering() {
        val mixed = line("S02E03", "S01E02", "S02E02")
        assertEquals(mapOf(2 to 1), previewEpisodeIndices(seasons, mixed, "测试剧", season(1)))
        assertEquals(mapOf(2 to 2, 3 to 0), previewEpisodeIndices(seasons, mixed, "测试剧", season(2)))
        val continuous = line("第6集", "第5集", "第4集", "第3集", "第2集", "第1集")
        assertEquals(mapOf(1 to 2, 2 to 1, 3 to 0), previewEpisodeIndices(seasons, continuous, "测试剧", season(2)))
    }

    @Test fun playerMenuPublishesTheViewedSeasonThenFillsOtherSeasonsWithoutMovingSourceRows() = runBlocking {
        val id = kotlin.random.Random.nextInt(1_000_000_000, Int.MAX_VALUE)
        val path = "/tv/$id/season/1"
        TmdbResponseCache.get(path, TmdbResponseCache.key(path, emptyMap())) {
            """{"season_number":1,"episodes":[{"season_number":1,"episode_number":2,"name":"第一季的重逢","overview":"第一季第二集简介"}]}"""
        }
        val source = line("S02E03", "S01E02", "未编号花絮", "S02E01")
        val updates = inlinePlayerEpisodeMetadata(id, seasons, source, "测试剧", season(2)).toList()
        assertEquals(2, updates.size)
        assertEquals(listOf("结局", null, null, "开场"), updates.first().map { it?.name })
        assertEquals(listOf("结局", "第一季的重逢", null, "开场"), updates.last().map { it?.name })
        assertEquals("第一季第二集简介", updates.last()[1]?.overview)
        val duplicate = line("重逢", "第2集", "开场", flag = "第二季")
        val unique = inlinePlayerEpisodeMetadata(id, seasons, duplicate, "测试剧", season(2)).toList().single()
        assertEquals(listOf(null, null, "开场"), unique.map { it?.name })
    }

    @Test fun onlyUniqueMatchesWithARealUrlCanPlay() {
        val partial = line("【03】结局", "删减片段", "重逢", flag = "第二季")
        assertEquals(mapOf(3 to 0, 2 to 2), previewEpisodeIndices(seasons, partial, "测试剧", season(2)))
        assertTrue(previewEpisodeIndices(seasons, partial, "测试剧", season(1)).isEmpty())
        val duplicate = PlaySource("第二季", listOf(Episode("[01]开场", "a"), Episode("第1集", "b"), Episode("第2集", " ")))
        assertTrue(previewEpisodeIndices(seasons, duplicate, "测试剧", season(2)).isEmpty())
        val ambiguous = line("第1集", "第2集", "第3集")
        assertTrue(previewEpisodeIndices(seasons, ambiguous, "测试剧", season(1)).isEmpty())
        val untitledSeasons = line("第1集", "第2集", "第3集", "第1集", "第2集", "第3集")
        assertTrue(previewEpisodeIndices(seasons, untitledSeasons, "测试剧", season(2)).isEmpty())
    }
}
