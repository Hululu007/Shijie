package com.github.tvbox.osc.mobile.ui.shortdrama

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.platform.app.InstrumentationRegistry
import com.github.tvbox.osc.mobile.data.shortdrama.DramaPlay
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Uses a generated local H.264 clip and real surfaces/decoders, with no source/network dependency. */
class DramaPlaybackSessionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val pool = DramaPlaybackPool()
    private val surfaces = mutableStateListOf<DramaDecoder>()
    private val owner = Any()
    private lateinit var clip: File

    @Before fun prepareClip() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        clip = File(instrumentation.targetContext.cacheDir, "drama-preload-test.mp4")
        instrumentation.context.assets.open("drama-preload-test.mp4").use { input ->
            clip.outputStream().use(input::copyTo)
        }
        compose.setContent {
            Column {
                surfaces.forEach { decoder ->
                    key(decoder) {
                        AndroidView(factory = { decoder.view }, modifier = Modifier.size(128.dp, 192.dp))
                    }
                }
            }
        }
    }

    @After fun releasePlayers() {
        compose.runOnUiThread { pool.clear(); surfaces.clear() }
        if (::clip.isInitialized) clip.delete()
    }

    private fun acquire(index: Int, foreground: Boolean) = pool.acquire(DramaDecoderKey(owner, 0, index), foreground) {
        DramaDecoder(compose.activity, DramaPlay(clip.toURI().toString()), loop = true)
    }!!

    @Test fun warmVideoRendersWhilePausedAndPromotionReusesItWithinTwoDecoderLimit() {
        lateinit var first: DramaDecoder
        lateinit var warm: DramaDecoder
        lateinit var next: DramaDecoder
        compose.runOnUiThread {
            first = acquire(0, true)
            warm = acquire(1, false)
            surfaces.addAll(listOf(first, warm))
            // Activating before PREPARED must still start after prepare completes.
            first.activate(true)
        }
        compose.waitUntil(15_000) { first.firstFrame && warm.firstFrame && first.position >= 500 }
        compose.runOnUiThread {
            assertNull(first.error)
            assertNull(warm.error)
            assertFalse(warm.wanted)
            assertFalse(warm.view.isPlaying)
            assertTrue("Warm video must not silently advance", warm.view.currentPosition <= 100)
            first.activate(false)
            assertSame("Promoting preload must reuse its real decoder", warm, acquire(1, true))
            warm.activate(true)
            next = acquire(2, false)
            surfaces.remove(first)
            surfaces.add(next)
            assertTrue(first.released)
            assertFalse(warm.released)
            assertEquals(2, pool.size)
            assertEquals(2, pool.peakSize)
        }
        compose.waitUntil(15_000) { warm.position >= 500 && next.firstFrame }
        var pausedAt = 0L
        compose.runOnUiThread {
            warm.activate(false)
            pausedAt = warm.view.currentPosition
            assertFalse(warm.view.isPlaying)
            assertFalse(next.view.isPlaying)
        }
        Thread.sleep(350)
        compose.runOnUiThread {
            assertTrue("Inactive decoder continued playing", warm.view.currentPosition - pausedAt < 80)
            pool.clear()
            assertEquals(0, pool.size)
            assertTrue(warm.released)
            assertTrue(next.released)
        }
    }

    @Test fun userPauseSurvivesTemporaryDeactivationAndReleasedDecoderCannotRestart() {
        lateinit var decoder: DramaDecoder
        compose.runOnUiThread {
            decoder = acquire(0, true)
            surfaces.add(decoder)
            decoder.activate(true)
        }
        compose.waitUntil(15_000) { decoder.firstFrame && decoder.position >= 300 }
        compose.runOnUiThread {
            decoder.toggle()
            decoder.activate(false)
            decoder.activate(true)
            assertFalse(decoder.wanted)
            assertFalse(decoder.view.isPlaying)
            decoder.toggle()
            assertTrue(decoder.wanted)
        }
        compose.waitUntil(5_000) { decoder.position >= 700 }
        compose.runOnUiThread {
            pool.clear()
            decoder.activate(true)
            decoder.toggle()
            assertTrue(decoder.released)
            assertFalse(decoder.wanted)
            assertFalse(decoder.playing)
        }
    }
}
