package com.github.tvbox.osc.mobile.ext.zhuiju.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeMapperTest {

    @Test fun parsesExplicitSeasonAndEpisodeFromName() {
        assertEquals(EpisodeMapper.Mapped(2, 5), EpisodeMapper.map("S02E05", null, null, null))
        assertEquals(EpisodeMapper.Mapped(2, 5), EpisodeMapper.map("第2季第5集", null, null, null))
        assertEquals(EpisodeMapper.Mapped(3, 12), EpisodeMapper.map("第三季 第十二集", null, null, 4))
    }

    @Test fun singleSeasonShowsUseEpisodeNumberOrIndex() {
        assertEquals(EpisodeMapper.Mapped(1, 5), EpisodeMapper.map("第五集", null, null, 1))
        assertEquals(EpisodeMapper.Mapped(1, 7), EpisodeMapper.map("07", null, null, 1))
        assertEquals(EpisodeMapper.Mapped(1, 4), EpisodeMapper.map("HD国语", 3, null, 1))
    }

    @Test fun selectedSeasonIsTrustedForMultiSeasonShows() {
        assertEquals(EpisodeMapper.Mapped(2, 6), EpisodeMapper.map("第6集", 5, 2, 3))
        assertEquals(EpisodeMapper.Mapped(2, 6), EpisodeMapper.map("正片", 5, 2, 3))
    }

    @Test fun uncertainMultiSeasonEpisodesAreNotReported() {
        // 多季剧、集名里没有季号、也没选过季：宁可不报
        assertNull(EpisodeMapper.map("第6集", 5, null, 3))
        assertNull(EpisodeMapper.map("第6集", 5, null, null))
        // 季号超出正片季数
        assertNull(EpisodeMapper.map("S05E01", null, null, 3))
        // 日期样式的集名不当集号
        assertNull(EpisodeMapper.map("20241120", null, null, 1))
    }

    @Test fun chineseNumbers() {
        assertEquals(10, EpisodeMapper.chineseNumber("十"))
        assertEquals(12, EpisodeMapper.chineseNumber("十二"))
        assertEquals(23, EpisodeMapper.chineseNumber("二十三"))
        assertEquals(105, EpisodeMapper.chineseNumber("一百零五"))
        assertNull(EpisodeMapper.chineseNumber("abc"))
    }
}

class ZhuijuProgressTest {

    private val progress = ZhuijuProgress(
        seasons = listOf(
            ZhuijuSeasonProgress(number = 1, aired = 10, total = 10, watched = (1..10).toSet()),
            ZhuijuSeasonProgress(number = 2, aired = 6, total = 12, watched = setOf(1, 2, 3)),
            ZhuijuSeasonProgress(number = 3, aired = 0, total = 8),
        ),
    )

    @Test fun countsOnlyAiredRegularEpisodes() {
        assertEquals(16, progress.aired)
        assertEquals(13, progress.completed)
        assertFalse(progress.isCaughtUp)
    }

    @Test fun nextEpisodeFollowsFurthestWatched() {
        assertEquals(2 to 4, progress.next)
        assertTrue(progress.nextIsAired)
        val caughtUp = progress.withWatched(2, listOf(4, 5, 6), true)
        assertEquals(2 to 7, caughtUp.next)
        assertFalse(caughtUp.nextIsAired)
        assertTrue(caughtUp.isCaughtUp)
    }

    @Test fun nothingWatchedStartsAtFirstEpisode() {
        val fresh = ZhuijuProgress(seasons = listOf(ZhuijuSeasonProgress(1, aired = 3, total = 8)))
        assertEquals(1 to 1, fresh.next)
    }

    @Test fun upToFillsEarlierSeasonsAndCurrentSeason() {
        val partial = ZhuijuProgress(
            seasons = listOf(
                ZhuijuSeasonProgress(1, aired = 4, watched = setOf(1, 3)),
                ZhuijuSeasonProgress(2, aired = 5),
            ),
        )
        assertEquals(mapOf(1 to listOf(2, 4), 2 to listOf(1, 2, 3)), partial.episodesUpTo(2, 3))
    }

    @Test fun unwatchRemovesEpisodes() {
        val next = progress.withWatched(1, listOf(10), false)
        assertFalse(next.isWatched(1, 10))
        assertEquals(12, next.completed)
    }
}
