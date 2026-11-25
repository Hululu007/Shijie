package com.github.tvbox.osc.player.danmu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * 逐帧引擎的时钟和轨道：用模拟的播放器（位置带采样抖动）驱动，检查每帧推进是否均匀、
 * 和视频是否同步、同一轨道上的弹幕是否会重叠。
 */
class FrameEngineTest {

    /** 模拟播放器：真实位置按倍速走，读数带 ±jitter 毫秒的噪声 */
    private class FakePlayer(var speed: Double = 1.0, val jitterMs: Double = 8.0, seed: Long = 7) {
        private val random = Random(seed)
        var positionAtStart = 0.0
        var startNs = 0L
        var stalledAt: Double? = null

        fun truePosition(ns: Long): Double = stalledAt ?: (positionAtStart + (ns - startNs) / 1e6 * speed)

        fun read(ns: Long): Long {
            val noise = if (stalledAt != null) 0.0 else (random.nextDouble() * 2 - 1) * jitterMs
            return (truePosition(ns) + noise).roundToLong()
        }

        fun changeSpeed(ns: Long, value: Double) {
            positionAtStart = truePosition(ns)
            startNs = ns
            speed = value
        }
    }

    private class Result(val steps: List<Double>, val syncErrors: List<Double>)

    /** 按 hz 出帧、每 250ms 采样一次，返回每帧推进量和每帧与真实位置的误差 */
    private fun run(hz: Double, seconds: Double, player: FakePlayer,
                    events: (Long, FrameClock) -> Unit = { _, _ -> }): Result {
        val clock = FrameClock()
        val period = (1e9 / hz).roundToLong()
        val sampleEvery = 250_000_000L
        var nextSample = 0L
        var lastPos = Long.MIN_VALUE
        var lastChange = 0L
        var last = Double.NaN
        val steps = ArrayList<Double>()
        val errors = ArrayList<Double>()
        var ns = 0L
        val end = (seconds * 1e9).toLong()
        while (ns <= end) {
            events(ns, clock)
            while (nextSample <= ns) {
                val pos = player.read(nextSample)
                val moved = pos != lastPos
                if (moved) {
                    lastPos = pos
                    lastChange = nextSample
                }
                val advancing = if (clock.isRunning) moved || nextSample - lastChange < 320_000_000L else moved
                clock.onSample(pos.toDouble(), nextSample, advancing, player.speed)
                nextSample += sampleEvery
            }
            val t = clock.frameTime(ns)
            if (!last.isNaN() && ns > 2_000_000_000L) {
                steps += t - last
                errors += abs(t - player.truePosition(ns))
            }
            last = t
            ns += period
        }
        return Result(steps, errors)
    }

    private fun p99(values: List<Double>): Double = values.sorted()[(values.size * 0.99).toInt().coerceAtMost(values.size - 1)]

    @Test fun everyFrameAdvancesEvenlyOnAnyRefreshRate() {
        for (hz in listOf(60.0, 90.0, 120.0, 144.0)) {
            val result = run(hz, 30.0, FakePlayer())
            val ideal = 1000.0 / hz
            val bad = result.steps.count { it < ideal * 0.93 || it > ideal * 1.07 }
            val repeated = result.steps.count { it <= 0.0 }
            assertEquals("${hz}Hz 出现停帧", 0, repeated)
            assertTrue("${hz}Hz 不均匀的帧 $bad / ${result.steps.size}", bad.toDouble() / result.steps.size < 0.005)
            assertTrue("${hz}Hz 同步误差 p99=${p99(result.syncErrors)}ms", p99(result.syncErrors) < 30.0)
        }
    }

    @Test fun speedChangeStaysSmoothAndInSync() {
        val player = FakePlayer()
        val change = 10_000_000_000L
        val result = run(120.0, 25.0, player) { ns, clock ->
            if (ns == change - change % 8_333_333L) {
                player.changeSpeed(ns, 2.0)
                clock.setSpeed(2.0, ns) // MyVideoView.setSpeed 立刻通知
            }
        }
        val after = result.steps.drop((9.0 * 120).toInt())
        assertTrue("倍速后有停帧", after.none { it <= 0.0 })
        assertTrue("倍速后同步误差 p99=${p99(result.syncErrors)}ms", p99(result.syncErrors) < 40.0)
    }

    @Test fun clockHoldsWhileBufferingAndResumesWithoutJump() {
        val player = FakePlayer(jitterMs = 0.0)
        var resumed = false
        val result = run(120.0, 20.0, player) { ns, _ ->
            if (ns >= 8_000_000_000L && player.stalledAt == null && !resumed) {
                player.stalledAt = player.truePosition(ns)
            }
            if (ns >= 10_000_000_000L && player.stalledAt != null) {
                player.positionAtStart = player.stalledAt!!
                player.startNs = ns
                player.stalledAt = null
                resumed = true
            }
        }
        // 缓冲恢复后时钟不跳：最大单帧推进不超过 3 帧的量
        assertTrue("恢复时跳了 ${result.steps.max()}ms", result.steps.max() < 1000.0 / 120 * 3)
        // 恢复两秒后重新跟上视频
        assertTrue(result.syncErrors.takeLast(120 * 5).all { it < 30.0 })
    }

    @Test fun seekRealignsImmediately() {
        val clock = FrameClock()
        clock.onSample(1000.0, 0L, true, 1.0)
        clock.frameTime(16_000_000L)
        clock.seek(60_000.0, 20_000_000L, false)
        assertEquals(60_000.0, clock.frameTime(30_000_000L), 0.001)
        assertFalse(clock.isRunning)
    }

    @Test fun scrollLanesNeverOverlap() {
        val lanes = FrameLanes()
        val width = 2400f
        val laneHeight = 46f
        lanes.configure(width, 1080f, laneHeight, 8f, 8)
        val duration = 9000.0 * 1.5
        val random = Random(3)
        data class Item(val lane: Int, val span: Int, val start: Double, val speed: Double, val w: Float)
        val placed = ArrayList<Item>()
        var t = 0.0
        repeat(4000) {
            t += random.nextDouble() * 120.0
            val w = 120f + random.nextFloat() * 900f
            val h = if (random.nextInt(8) == 0) laneHeight * 1.44f else laneHeight
            val span = lanes.spanOf(h)
            val speed = (width + w) / duration
            val lane = lanes.placeScroll(false, t, speed, w, span)
            if (lane >= 0) placed += Item(lane, span, t, speed, w)
        }
        assertTrue("一条都没放下", placed.size > 500)
        // 同一轨道上任意两条在任意时刻都不重叠
        for (i in placed.indices) {
            val a = placed[i]
            for (j in i + 1 until placed.size) {
                val b = placed[j]
                if (b.start > a.start + duration) break
                val shared = a.lane < b.lane + b.span && b.lane < a.lane + a.span
                if (!shared) continue
                var time = b.start
                while (time <= a.start + duration) {
                    val ax = width - a.speed * (time - a.start)
                    val bx = width - b.speed * (time - b.start)
                    val overlap = bx < ax + a.w - 0.5 && ax < bx + b.w - 0.5 && ax + a.w > 0 && bx < width
                    assertFalse("轨道 ${a.lane} 在 $time 重叠", overlap)
                    time += 50.0
                }
            }
        }
    }

    @Test fun fixedLanesWaitForTheirDuration() {
        val lanes = FrameLanes()
        lanes.configure(1920f, 1080f, 40f, 4f, 2)
        assertEquals(0, lanes.placeFixed(false, 0.0, 3800.0, 1))
        assertEquals(1, lanes.placeFixed(false, 100.0, 3800.0, 1))
        assertEquals(-1, lanes.placeFixed(false, 200.0, 3800.0, 1))
        assertEquals(0, lanes.placeFixed(false, 3800.0, 3800.0, 1))
    }
}
