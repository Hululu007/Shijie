package com.github.tvbox.osc.mobile.ui.shortdrama

import kotlin.math.max

internal data class DramaDanmakuItem(val timeMs: Long, val text: String, val color: Int = -1)

internal data class DramaDanmakuOptions(
    val enabled: Boolean = true,
    val opacity: Float = 1f,
    val fontScale: Float = 1f,
    val durationSeconds: Float = 8f,
    val area: Float = .5f,
    val stroke: Float = 1.5f,
)

/** Media-time layout independent of Android, with no per-frame lane collections. */
internal class ShortDramaDanmakuLayout {
    internal data class Entry(val item: DramaDanmakuItem, val index: Int, val width: Float,
                              val startMs: Double, val durationMs: Double, val lane: Int,
                              val velocity: Double, val height: Float, val span: Int) {
        fun xAt(timeMs: Double, screenWidth: Int): Float =
            (screenWidth - velocity * (timeMs - startMs)).toFloat()
    }

    private var items: List<DramaDanmakuItem> = emptyList()
    private val active = ArrayList<Entry>()
    val entries: List<Entry> get() = active
    private var lanes = arrayOfNulls<Entry>(0)
    private var width = 0
    private var height = 0
    private var lineHeight = 0f
    private var gap = 0f
    private var durationMs = 8000.0
    private var velocity = 0.0
    private var maxTextLength = 0
    private var lookbackMs = 8000.0
    private var geometryVersion = 0
    private var next = 0
    private var rebuild = true
    private var widths = FloatArray(0)
    private var heights = FloatArray(0)
    var measureHeight: ((String) -> Float)? = null

    fun setItems(data: List<DramaDanmakuItem>) {
        if (items === data) return
        items = data
        maxTextLength = data.maxOfOrNull { it.text.length } ?: 0
        updateLookback()
        widths = FloatArray(data.size) { Float.NaN }
        heights = FloatArray(data.size) { Float.NaN }
        rebuild = true
    }

    fun configure(width: Int, height: Int, lineHeight: Float, gap: Float,
                  durationMs: Double, geometryVersion: Int) {
        if (this.width == width && this.height == height && this.lineHeight == lineHeight &&
            this.gap == gap && this.durationMs == durationMs && this.geometryVersion == geometryVersion) return
        val fontChanged = this.geometryVersion != geometryVersion || this.lineHeight != lineHeight
        this.width = width
        this.height = height
        this.lineHeight = lineHeight
        this.gap = gap
        this.durationMs = durationMs
        this.geometryVersion = geometryVersion
        velocity = (width + minOf(width * .2, lineHeight * 10.0)) / durationMs
        // XML input is limited to 80 UTF-16 units. This conservative font bound
        // keeps long comments in the seek window without measuring the dataset.
        updateLookback()
        lanes = arrayOfNulls(if (height >= lineHeight && lineHeight > 0f) (height / lineHeight).toInt().coerceIn(1, 64) else 0)
        if (fontChanged) { widths.fill(Float.NaN); heights.fill(Float.NaN) }
        rebuild = true
    }

    fun invalidate() { rebuild = true }

    private fun updateLookback() {
        lookbackMs = if (velocity > 0.0)
            (width + maxTextLength * lineHeight * 2.0 + 512.0) / velocity else durationMs
    }

    fun advance(timeMs: Double, measure: (String) -> Float) {
        if (width <= 0 || lanes.isEmpty()) { active.clear(); return }
        if (rebuild) {
            rebuild = false
            active.clear()
            lanes.fill(null)
            next = max(lowerBound(timeMs - lookbackMs), upperBound(timeMs) - SCAN_BUDGET)
        }
        removeExpired(timeMs)
        var examined = 0
        while (next < items.size && items[next].timeMs <= timeMs && examined++ < SCAN_BUDGET) {
            val index = next++
            val item = items[index]
            if (timeMs - item.timeMs >= lookbackMs) continue
            if (active.size >= 256) continue
            var measured = widths[index]
            if (measured.isNaN()) {
                measured = measure(item.text)
                widths[index] = measured
                heights[index] = measureHeight?.invoke(item.text) ?: lineHeight
            }
            if (!measured.isFinite() || measured <= 0f) continue
            val itemHeight = heights[index].takeIf { it.isFinite() && it > 0f } ?: lineHeight
            val span = kotlin.math.ceil(itemHeight / lineHeight).toInt().coerceAtLeast(1)
            if (span > lanes.size) continue
            val itemDuration = (width + measured) / velocity
            if (timeMs - item.timeMs >= itemDuration) continue
            laneLoop@ for (lane in 0..lanes.size - span) {
                for (slot in lane until lane + span) {
                    val previous = lanes[slot]
                    if (previous != null) {
                        val elapsed = item.timeMs - previous.startMs
                        if (elapsed < 0 || previous.velocity * elapsed < previous.width + gap ||
                            (previous.startMs + previous.durationMs - item.timeMs) * velocity > width) continue@laneLoop
                    }
                }
                val entry = Entry(item, index, measured, item.timeMs.toDouble(), itemDuration, lane, velocity, itemHeight, span)
                for (slot in lane until lane + span) lanes[slot] = entry
                active.add(entry)
                break
            }
        }
        // A burst beyond the bounded rebuild budget must not occupy later frames.
        if (next < items.size && items[next].timeMs <= timeMs) next = upperBound(timeMs)
    }

    private fun removeExpired(timeMs: Double) {
        var write = 0
        val count = active.size
        for (i in 0 until count) {
            val entry = active[i]
            if (timeMs >= entry.startMs && timeMs - entry.startMs < entry.durationMs) {
                if (write != i) active[write] = entry
                write++
            }
        }
        for (i in count - 1 downTo write) active.removeAt(i)
    }

    private companion object { const val SCAN_BUDGET = 256 }

    private fun lowerBound(timeMs: Double): Int {
        var low = 0; var high = items.size
        while (low < high) { val middle = (low + high) ushr 1
            if (items[middle].timeMs < timeMs) low = middle + 1 else high = middle }
        return low
    }

    private fun upperBound(timeMs: Double): Int {
        var low = 0; var high = items.size
        while (low < high) { val middle = (low + high) ushr 1
            if (items[middle].timeMs <= timeMs) low = middle + 1 else high = middle }
        return low
    }
}
