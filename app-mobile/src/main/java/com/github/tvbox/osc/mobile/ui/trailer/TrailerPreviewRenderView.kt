package com.github.tvbox.osc.mobile.ui.trailer

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.view.View
import kotlinx.coroutines.CompletableDeferred
import xyz.doikki.videoplayer.render.TextureRenderView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A decoded frame can contain letterboxing even when the player itself fills the poster. */
internal data class PreviewContentRect(
    val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f,
) {
    fun closeTo(other: PreviewContentRect) = listOf(
        left - other.left, top - other.top, right - other.right, bottom - other.bottom,
    ).all { abs(it) <= .015f }

    fun union(other: PreviewContentRect) = PreviewContentRect(
        min(left, other.left), min(top, other.top), max(right, other.right), max(bottom, other.bottom),
    )
}

/** Only paired, nearly black borders count; an entirely dark frame supplies no evidence. */
internal fun previewContentRect(pixels: IntArray, width: Int, height: Int): PreviewContentRect? {
    fun channel(pixel: Int) = max((pixel shr 16) and 255, max((pixel shr 8) and 255, pixel and 255))
    if (pixels.count { channel(it) > 32 } < pixels.size / 20) return null
    fun row(y: Int) = (0 until width).count { channel(pixels[y * width + it]) > 12 } <= width / 100
    fun column(x: Int) = (0 until height).count { channel(pixels[it * width + x]) > 12 } <= height / 100
    fun border(size: Int, dark: (Int) -> Boolean): Int = (0 until size).firstOrNull { !dark(it) } ?: size
    fun paired(a: Int, b: Int, size: Int): Pair<Float, Float> {
        if (min(a, b) < max(2, size / 50) || max(a, b) > size * .28f || abs(a - b) > max(2f, size * .025f)) {
            return 0f to 0f
        }
        // Include the downsampled boundary pixel so compression and filtering cannot leave a black seam.
        return (a + 1f) / size to (b + 1f) / size
    }
    val (top, bottom) = paired(border(height, ::row), border(height) { row(height - 1 - it) }, height)
    val (left, right) = paired(border(width, ::column), border(width) { column(width - 1 - it) }, width)
    return PreviewContentRect(left, top, 1f - right, 1f - bottom)
}

internal class TrailerPreviewRenderView(context: Context) : TextureRenderView(context) {
    val cropReady = CompletableDeferred<Unit>()
    private var sourceWidth = 0
    private var sourceHeight = 0
    private var content = PreviewContentRect()
    private var candidate: PreviewContentRect? = null
    private var matchingFrames = 0
    private var firstSample = 0L
    private var lastSample = 0L
    private val pixels = IntArray(192 * 192)

    init {
        // The poster stays visible while the decoder produces its first frames.
        // An explicit output also lets an initially transparent preview start decoding.
        setOpaque(false)
        val output = SurfaceTexture(false)
        setSurfaceTexture(output)
        onSurfaceTextureAvailable(output, width, height)
    }

    override fun setVideoSize(videoWidth: Int, videoHeight: Int) {
        sourceWidth = videoWidth
        sourceHeight = videoHeight
        super.setVideoSize(videoWidth, videoHeight)
        applyContentCrop()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        applyContentCrop()
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
        super.onSurfaceTextureUpdated(surface)
        if (cropReady.isCompleted || sourceWidth <= 0 || sourceHeight <= 0) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastSample < 120) return
        lastSample = now
        if (firstSample == 0L) firstSample = now
        val bitmap = getBitmap(192, 192) ?: return
        val detected = try {
            bitmap.getPixels(pixels, 0, 192, 0, 0, 192, 192)
            previewContentRect(pixels, 192, 192)
        } finally {
            bitmap.recycle()
        }
        if (detected != null) {
            val previous = candidate
            if (previous != null && previous.closeTo(detected)) {
                candidate = previous.union(detected)
                matchingFrames++
            } else {
                candidate = detected
                matchingFrames = 1
            }
            if (matchingFrames >= 3) {
                content = requireNotNull(candidate)
                applyContentCrop()
                cropReady.complete(Unit)
            }
        }
        if (now - firstSample >= 1_200) cropReady.complete(Unit)
    }

    private fun applyContentCrop() {
        val slot = parent as? View ?: return
        if (width <= 0 || height <= 0 || sourceWidth <= 0 || sourceHeight <= 0 || slot.width <= 0 || slot.height <= 0) return
        val originalScale = max(slot.width.toFloat() / sourceWidth, slot.height.toFloat() / sourceHeight)
        val croppedScale = max(slot.width / (sourceWidth * (content.right - content.left)),
            slot.height / (sourceHeight * (content.bottom - content.top)))
        val zoom = croppedScale / originalScale
        val matrix = Matrix().apply {
            setScale(zoom, zoom)
            postTranslate(width / 2f - width * (content.left + content.right) / 2f * zoom,
                height / 2f - height * (content.top + content.bottom) / 2f * zoom)
        }
        setTransform(matrix)
    }
}
