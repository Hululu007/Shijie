package com.github.tvbox.osc.mobile.ui.tmdb

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.tmdb.TmdbCastMember
import com.github.tvbox.osc.mobile.tmdb.TmdbCredits
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TmdbLandscapeCastTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun actorsWithoutPersonIdsRemainVisibleAndDoNotOpenPersonDetails() {
        val opened = mutableListOf<Int>()
        showCast(listOf(actor(0, "演员甲"), actor(0, "演员乙")), opened::add)

        for (name in listOf("演员甲", "演员乙")) {
            compose.onNodeWithText(name).performScrollTo().assertIsDisplayed().performClick()
        }
        compose.runOnIdle { assertEquals(emptyList<Int>(), opened) }
    }

    @Test fun repeatedPersonIdsKeepBothRolesAndOpenTheRealPersonId() {
        val opened = mutableListOf<Int>()
        showCast(listOf(actor(42, "角色甲"), actor(42, "角色乙")), opened::add)

        for (name in listOf("角色甲", "角色乙")) {
            compose.onNodeWithText(name).performScrollTo().assertIsDisplayed().performClick()
        }
        compose.runOnIdle { assertEquals(listOf(42, 42), opened) }
    }

    private fun actor(id: Int, name: String) =
        TmdbCastMember(id, name, character = null, profilePath = null, order = null)

    private fun showCast(cast: List<TmdbCastMember>, onOpenPerson: (Int) -> Unit) {
        val state = TmdbDetailUiState(loading = false, credits = TmdbCredits(cast, emptyList()))
        val vm = TmdbDetailViewModel()
        compose.setContent {
            TmdbLandscapeLayout(
                state = state,
                vm = vm,
                isMovie = true,
                hasVod = false,
                canShowEpisodes = false,
                previewPlayback = null,
                trailers = emptyList(),
                onTrailer = {},
                previewEnabled = false,
                screenHeight = 300.dp,
                onBack = {},
                onPlay = {},
                onEditMatch = {},
                onEpisodes = {},
                actions = emptyList(),
                onAction = {},
                onRefreshArtwork = {},
                onOpenPerson = onOpenPerson,
                onOpenSeason = { _, _ -> },
                onOpenItem = { _, _ -> },
            )
        }
    }
}
