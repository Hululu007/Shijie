package com.github.tvbox.osc.mobile.ui.shortdrama

import android.graphics.Color
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ShortDramaDanmakuTest {
    @get:Rule val compose = createComposeRule()

    @Test fun nonPositiveInvalidAndBlankCommentsAreDiscardedAndTheTimelineIsSorted() {
        val items = parseShortDramaDanmaku("""
            <i><d p="0,1,25,16777215">zero</d><d p="-1,1,25,16777215">negative</d>
            <d p="oops,1,25,16777215">invalid</d><d p="1,1,25,16777215"> </d>
            <d p="2.5,1,25,16777215">later</d><d p="0.001,1,25,16777215">first</d></i>
        """.trimIndent())
        assertEquals(listOf(1L, 2500L), items.map { it.timeMs })
        assertEquals(listOf("first", "later"), items.map { it.text })
    }

    @Test fun sourceColorsAndXmlEntitiesSurviveParsing() {
        val items = parseShortDramaDanmaku("""
            <d p="1,1,25,16711680">&lt;红果&gt; &quot;好看&quot; &apos;剧&apos; &amp;</d>
            <d p="2,1,25,0">fallback</d><d p="3,1,25,wrong">fallback2</d>
        """.trimIndent())
        assertEquals("<红果> \"好看\" '剧' &", items[0].text)
        assertEquals(Color.RED, items[0].color)
        assertEquals(Color.WHITE, items[1].color)
        assertEquals(Color.WHITE, items[2].color)
    }

    @Test fun eightyCharacterLimitIsAppliedAfterUnescaping() {
        val accepted = "剧".repeat(80)
        val tooLong = "剧".repeat(81)
        val items = parseShortDramaDanmaku("<d p=\"1\">$accepted</d><d p=\"2\">$tooLong</d><d p=\"3\">${"&amp;".repeat(80)}</d>")
        assertEquals(2, items.size)
        assertEquals(accepted, items[0].text)
        assertEquals("&".repeat(80), items[1].text)
        assertTrue(parseShortDramaDanmaku("not xml").isEmpty())
    }

    @Test fun danmakuLayerDoesNotConsumeVerticalSwipesOrDoubleTaps() {
        var settledPage = 0
        var doubleTaps = 0
        compose.setContent {
            val pager = rememberPagerState { 3 }
            val currentPage = pager.settledPage
            SideEffect { settledPage = currentPage }
            Box(Modifier.size(320.dp, 540.dp).testTag("drama").pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { doubleTaps++ })
            }) {
                VerticalPager(state = pager, modifier = Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize()) }
                ShortDramaDanmaku(
                    items = listOf(DramaDanmakuItem(1000, "弹幕穿透")),
                    options = DramaDanmakuOptions(), position = { 1000 }, playing = { false },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        compose.onNodeWithTag("drama").performTouchInput { swipeUp() }
        compose.waitUntil(5_000) { settledPage == 1 }
        assertEquals(1, settledPage)
        compose.onNodeWithTag("drama").performTouchInput { doubleClick() }
        compose.waitForIdle()
        assertEquals(1, doubleTaps)
    }
}
