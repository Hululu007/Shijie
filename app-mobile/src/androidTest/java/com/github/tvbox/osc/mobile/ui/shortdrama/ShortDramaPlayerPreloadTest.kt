package com.github.tvbox.osc.mobile.ui.shortdrama

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.github.tvbox.osc.mobile.data.shortdrama.*
import com.github.tvbox.osc.mobile.ui.theme.KoreplayTheme
import com.github.tvbox.osc.mobile.ui.theme.ThemeConfig
import com.github.tvbox.osc.mobile.ui.theme.ThemeMode
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import xyz.doikki.videoplayer.player.VideoView
import java.io.File

/** The actual composable/pager and real video decoders, isolated from background source updates. */
class ShortDramaPlayerPreloadTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val pool = DramaPlaybackPool()
    private val sourceKey = "test-preload-${System.nanoTime()}"
    private var shown by mutableStateOf(true)
    private var active by mutableStateOf(true)
    private lateinit var clip: File

    @Before fun useManualFramesForTheContinuouslyUpdatingPlayer() {
        // Playback updates progress continuously. Advance frames explicitly so Espresso
        // does not wait for an idle state that a playing pager never promises.
        compose.mainClock.autoAdvance = false
    }

    private fun waitForPlayback(timeoutMs: Long, condition: () -> Boolean) {
        compose.waitUntil(timeoutMs) {
            compose.mainClock.advanceTimeByFrame()
            condition()
        }
    }

    @After fun cleanUp() {
        compose.runOnUiThread { shown = false }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.runOnUiThread { pool.clear() }
        ShortDramaRepository.removeHistory(sourceKey, "fixture")
        if (::clip.isInitialized) clip.delete()
    }

    private fun players(): List<VideoView<*>> {
        val result = mutableListOf<VideoView<*>>()
        fun visit(view: View) {
            if (view is VideoView<*>) result.add(view)
            else if (view is ViewGroup) for (index in 0 until view.childCount) visit(view.getChildAt(index))
        }
        instrumentation.runOnMainSync { visit(compose.activity.window.decorView) }
        return result
    }

    private fun onMain(predicate: () -> Boolean): Boolean {
        var result = false
        instrumentation.runOnMainSync { result = predicate() }
        return result
    }

    /** Playback keeps recomposing the frame, so gestures go through the input queue instead of compose's idle sync. */
    private fun swipeUp() {
        var x = 0f
        var y = 0f
        var step = 0f
        instrumentation.runOnMainSync {
            val root = compose.activity.window.decorView
            val location = IntArray(2)
            root.getLocationOnScreen(location)
            x = location[0] + root.width * .5f
            y = location[1] + root.height * .85f
            step = root.height * .7f / 9
        }
        val start = SystemClock.uptimeMillis()
        instrumentation.sendPointerSync(MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x, y, 0))
        repeat(9) {
            y -= step
            instrumentation.sendPointerSync(MotionEvent.obtain(start, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, x, y, 0))
            compose.mainClock.advanceTimeByFrame()
            Thread.sleep(12)
        }
        instrumentation.sendPointerSync(MotionEvent.obtain(start, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0))
    }

    @Test fun swipingPromotesWarmPlayerAndLeavingReleasesBothThenRestoresPlayback() {
        clip = File(instrumentation.targetContext.cacheDir, "drama-pager-test.mp4")
        instrumentation.context.assets.open("drama-preload-test.mp4").use { input -> clip.outputStream().use(input::copyTo) }
        val detail = DramaDetail(DramaItem(id = "fixture", name = "本地预载验证", sourceKey = sourceKey),
            listOf(DramaPlaySource("local", List(5) { DramaEpisode("第${it + 1}集", clip.toURI().toString()) })))
        compose.setContent {
            KoreplayTheme(ThemeConfig(mode = ThemeMode.DARK)) {
                CompositionLocalProvider(LocalDramaPlaybackPool provides pool) {
                    if (shown) ShortDramaPlayer(detail, active = active, onBack = {}, onDetails = {}, onComments = { _, _ -> },
                        resolvePlay = { _, _, url -> DramaPlay(url) })
                }
            }
        }
        try {
            waitForPlayback(15_000) {
                val current = players()
                onMain { current.size == 2 && current.count { it.isPlaying } == 1 && current.all { it.duration > 0 } }
            }
        } catch (failure: Throwable) {
            val current = players()
            var state = ""
            onMain {
                state = "pool=${pool.size}, lifecycle=${compose.activity.lifecycle.currentState}, views=" +
                    current.joinToString { "${it.currentPlayState}/${it.isPlaying}/${it.duration}" }
                true
            }
            throw AssertionError("$state", failure)
        }
        lateinit var warm: VideoView<*>
        val initial = players()
        instrumentation.runOnMainSync { warm = initial.first { !it.isPlaying } }
        swipeUp()
        try {
            waitForPlayback(10_000) { onMain { warm.isPlaying && warm.currentPosition > 300 } }
        } catch (failure: Throwable) {
            val current = players()
            var state = ""
            onMain {
                state = "pool=${pool.size}, warm=${warm.currentPlayState}/${warm.isPlaying}/${warm.currentPosition}, views=" +
                    current.joinToString { "warm=${it === warm}:${it.currentPlayState}/${it.isPlaying}/${it.currentPosition}" }
                true
            }
            throw AssertionError("$state", failure)
        }
        assertTrue("The next page recreated its warmed VideoView", players().any { it === warm })
        repeat(2) { swipeUp() }
        waitForPlayback(10_000) {
            val current = players()
            onMain { current.count { it.isPlaying } == 1 && current.any { it.currentPosition > 300 } }
        }
        compose.runOnUiThread { assertEquals(2, pool.peakSize); active = false }
        waitForPlayback(5_000) { onMain { pool.size == 0 } }
        assertTrue(players().isEmpty())
        compose.runOnUiThread { active = true }
        waitForPlayback(10_000) {
            val current = players()
            onMain { current.count { it.isPlaying } == 1 && current.any { it.currentPosition > 300 } }
        }
        compose.runOnUiThread { assertEquals(2, pool.peakSize) }
    }
}
