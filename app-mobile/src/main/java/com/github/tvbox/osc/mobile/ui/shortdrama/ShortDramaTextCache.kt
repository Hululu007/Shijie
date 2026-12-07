package com.github.tvbox.osc.mobile.ui.shortdrama

import android.graphics.Bitmap
import java.util.LinkedHashMap
import kotlin.math.ceil
import kotlin.math.sqrt

/** Only entered comments get a raster; every allocation is covered by this budget. */
internal class ShortDramaTextCache(
    val budgetBytes: Long = minOf(8L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 64).coerceAtLeast(256 * 1024),
) {
    internal class Image(val bitmap: Bitmap, val scale: Float) { var pinned = false }
    private val images = LinkedHashMap<Int, Image>(64, .75f, true)
    var bytes: Long = 0; private set

    operator fun get(index: Int): Image? = images[index]

    fun beginFrame(entries: List<ShortDramaDanmakuLayout.Entry>) {
        for (image in images.values) image.pinned = false
        for (entry in entries) images[entry.index]?.pinned = true
    }

    fun allocate(width: Float, height: Float): Image? {
        if (!width.isFinite() || !height.isFinite() || width <= 0f || height <= 0f) return null
        // Very long/large text still keeps its logical size. Only its raster is
        // reduced, so GPU texture limits and a single entry cannot exhaust RAM.
        val pixels = (budgetBytes / 16L).coerceAtLeast(1L).toDouble()
        val scale = minOf(1.0, 8192.0 / width, 2048.0 / height, sqrt(pixels / (width.toDouble() * height))).toFloat()
        val bitmapWidth = ceil(width * scale).toInt().coerceAtLeast(1)
        val bitmapHeight = ceil(height * scale).toInt().coerceAtLeast(1)
        val needed = bitmapWidth.toLong() * bitmapHeight * 4L
        if (needed > budgetBytes) return null
        trimTo(budgetBytes - needed)
        if (bytes + needed > budgetBytes) return null
        return try {
            Image(Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888).apply {
                density = Bitmap.DENSITY_NONE
            }, scale)
        } catch (_: OutOfMemoryError) { null }
    }

    fun put(index: Int, image: Image) {
        images.remove(index)?.let { bytes -= it.bitmap.allocationByteCount; it.bitmap.recycle() }
        val needed = image.bitmap.allocationByteCount.toLong()
        trimTo(budgetBytes - needed)
        images[index] = image
        image.pinned = true
        bytes += needed
    }

    fun clear() {
        for (image in images.values) image.bitmap.recycle()
        images.clear()
        bytes = 0L
    }

    private fun trimTo(targetBytes: Long) {
        val iterator = images.entries.iterator()
        while (iterator.hasNext() && bytes > targetBytes) {
            val image = iterator.next().value
            if (image.pinned) continue
            bytes -= image.bitmap.allocationByteCount
            iterator.remove()
            image.bitmap.recycle()
        }
    }
}
