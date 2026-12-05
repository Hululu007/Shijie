package com.github.tvbox.osc.mobile.ui.tmdb

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import com.github.tvbox.osc.mobile.data.Episode
import com.github.tvbox.osc.mobile.data.PlaySource
import com.github.tvbox.osc.mobile.data.QualityItem
import com.github.tvbox.osc.mobile.ui.player.EpisodePanel
import com.github.tvbox.osc.mobile.ui.theme.KoreplayTheme
import com.github.tvbox.osc.mobile.ui.theme.ThemeConfig
import com.github.tvbox.osc.mobile.ui.theme.UiStyle
import com.github.tvbox.osc.mobile.ui.theme.WithUiStyle
import java.io.File
import me.jessyan.autosize.AutoSize
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Uses the real sheet and controls with local data; no playback, artwork requests or preference writes. */
class TmdbStyle2SheetTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val artwork = PortraitSheetArtwork(tint = Color(0xFF38434E))

    @Test fun episodeControlsLeaveRoomForEpisodesAndKeepOriginalIndicesAcrossPages() {
        val episodes = (1..130).map { Episode("第${it}集", "fixture:$it") }
        val sources = listOf(PlaySource("主源", episodes), PlaySource("备用源", episodes))
        val qualities = listOf(QualityItem("720p", "fixture:720"), QualityItem("1080p", "fixture:1080"))
        var source by mutableIntStateOf(0)
        var quality by mutableIntStateOf(0)
        var picked: Int? = null
        var dismissCount = 0
        show(heightDp = 320) {
            TmdbStyle2Sheet("选集", artwork, onDismiss = { dismissCount++ }) {
                EpisodePanel(
                    sources = sources, sourceIndex = source, episodeIndex = 0,
                    onSelectSource = { source = it }, onPickEpisode = { picked = it },
                    onDismiss = { dismissCount++ }, qualities = qualities, qualityIndex = quality,
                    onSelectQuality = { quality = it }, allowDisplayModeSwitch = false, hasSheetHeader = true,
                )
            }
        }

        screenshot("tmdb-style2-episodes-short.png")
        compose.onNodeWithText("第1集").assertIsDisplayed()
        compose.onNodeWithTag("tmdbCompactEpisodeOptions").assertIsDisplayed()
        val options = compose.onNodeWithTag("tmdbCompactEpisodeOptions")
        options.performScrollToNode(hasText("备用源"))
        compose.onNodeWithText("备用源").performClick().assertIsSelected()
        options.performScrollToNode(hasText("1080p"))
        compose.onNodeWithText("1080p").performClick().assertIsSelected()
        options.performScrollToNode(hasText("51-100"))
        compose.onNodeWithText("51-100").performClick().assertIsSelected()
        compose.onNodeWithText("第51集").assertIsDisplayed()
        compose.onNodeWithText("第1集").assertDoesNotExist()

        options.performScrollToNode(hasText("101-130"))
        compose.onNodeWithText("101-130").performClick().assertIsSelected()
        compose.onNodeWithText("第101集").assertIsDisplayed()
        val grid = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and
            hasAnyAncestor(hasTestTag("playerEpisodePanel"))
        compose.onNode(grid).performScrollToIndex(29)
        compose.onNodeWithText("第130集").assertIsDisplayed()
        screenshot("tmdb-style2-episodes-page3.png")
        compose.onNodeWithText("第130集").performClick()
        compose.runOnIdle {
            assertEquals(1, source)
            assertEquals(1, quality)
            assertEquals(129, picked)
            assertEquals(1, dismissCount)
        }
    }

    private fun show(heightDp: Int, content: @Composable () -> Unit) {
        compose.activityRule.scenario.onActivity { AutoSize.cancelAdapt(it) }
        compose.setContent {
            KoreplayTheme(ThemeConfig(uiStyle = UiStyle.CLASSIC)) {
                val configuration = Configuration(LocalConfiguration.current).apply {
                    orientation = Configuration.ORIENTATION_LANDSCAPE
                    screenWidthDp = 844
                    screenHeightDp = heightDp
                    smallestScreenWidthDp = heightDp
                }
                CompositionLocalProvider(LocalConfiguration provides configuration) {
                    WithUiStyle(UiStyle.CLASSIC) {
                        Box(Modifier.fillMaxSize().background(Color(0xFF152128))) { content() }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun screenshot(name: String) {
        compose.waitForIdle()
        val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            File(instrumentation.targetContext.cacheDir, name).outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            image.recycle()
        }
    }
}
