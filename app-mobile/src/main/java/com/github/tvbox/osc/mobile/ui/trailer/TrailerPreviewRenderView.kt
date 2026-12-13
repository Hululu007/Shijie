package com.github.tvbox.osc.mobile.ui.trailer

import android.content.Context
import android.graphics.Bitmap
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
    val hasCrop get() = left > 0f || top > 0f || right < 1f || bottom < 1f

    fun closeTo(other: PreviewContentRect) = listOf(
        left - other.left, top - other.top, right - other.right, bottom - other.bottom,
    ).all { abs(it) <= .015f }

    fun union(other: PreviewContentRect) = PreviewContentRect(
        min(left, other.left), min(top, other.top), max(right, other.right), max(bottom, other.bottom),
    )
}

/** Detect baked-in black borders while rejecting frames that are simply dark. */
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
    val rawTop = border(height, ::row)
    val rawBottom = border(height) { row(height - 1 - it) }
    val rawLeft = border(width, ::column)
    val rawRight = border(width) { column(width - 1 - it) }
    val symmetric = paired(rawTop, rawBottom, height)
    val (top, bottom) = when {
        symmetric.first > 0f -> symmetric
        // Many broadcast trailers carry a matte on only one edge. Accept a larger, isolated edge
        // after the caller confirms it across multiple frames; small dark scene areas are ignored.
        rawTop >= max(4f, height * .04f).toInt() && rawTop <= height * .28f && rawBottom <= height * .015f ->
            (rawTop + 1f) / height to 0f
        rawBottom >= max(4f, height * .04f).toInt() && rawBottom <= height * .28f && rawTop <= height * .015f ->
            0f to (rawBottom + 1f) / height
        else -> 0f to 0f
    }
    // Keep horizontal crop conservative: portrait footage and naturally dark side regions are common.
    val (left, right) = paired(rawLeft, rawRight, width)
    return PreviewContentRect(left, top, 1f - right, 1f - bottom)
}

internal class TrailerPreviewRenderView(context: Context) : TextureRenderView(context) {
    private companion object {
        const val SAMPLE_SIZE = 192
        const val SAMPLE_INTERVAL_MS = 120L
        const val MATCHING_SAMPLES_REQUIRED = 3
    }

    val cropReady = CompletableDeferred<Unit>()
    private var sourceWidth = 0
    private var sourceHeight = 0
    private var content = PreviewContentRect()
    private var cropScanFinished = false
    private var candidate: PreviewContentRect? = null
    private var matchingFrames = 0
    private var lastSample = 0L
    private val pixels = IntArray(SAMPLE_SIZE * SAMPLE_SIZE)
    private var sampleBitmap: Bitmap? = null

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

    override fun release() {
        finishCropScan()
        super.release()
    }

    fun finishCropScan() {
        cropScanFinished = true
        sampleBitmap?.recycle()
        sampleBitmap = null
        cropReady.complete(Unit)
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
        super.onSurfaceTextureUpdated(surface)
        if (cropScanFinished || sourceWidth <= 0 || sourceHeight <= 0) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastSample < SAMPLE_INTERVAL_MS) return
        lastSample = now
        val bitmap = sampleBitmap ?: Bitmap.createBitmap(SAMPLE_SIZE, SAMPLE_SIZE, Bitmap.Config.ARGB_8888)
            .also { sampleBitmap = it }
        val detected = getBitmap(bitmap)?.let {
            it.getPixels(pixels, 0, SAMPLE_SIZE, 0, 0, SAMPLE_SIZE, SAMPLE_SIZE)
            previewContentRect(pixels, SAMPLE_SIZE, SAMPLE_SIZE)
        }
        // Opening logos and fades can precede the matte. Require consecutive samples of it.
        if (detected == null || !detected.hasCrop) {
            candidate = null
            matchingFrames = 0
            return
        }
        val previous = candidate
        val next = if (previous != null && previous.closeTo(detected)) {
            matchingFrames++
            previous.union(detected)
        } else {
            matchingFrames = 1
            detected
        }
        candidate = next
        if (matchingFrames >= MATCHING_SAMPLES_REQUIRED) {
            content = next
            applyContentCrop()
            finishCropScan()
        }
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
