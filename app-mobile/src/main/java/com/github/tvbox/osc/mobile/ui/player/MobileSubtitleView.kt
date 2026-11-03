package com.github.tvbox.osc.mobile.ui.player

import android.content.Context
import android.graphics.Color
import android.widget.FrameLayout
import androidx.media3.common.text.Cue
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import xyz.doikki.videoplayer.player.VideoView
import xyz.doikki.videoplayer.render.MeasureHelper

/** Keeps bitmap and styled text cues within the same viewport as the video. */
internal class MobileSubtitleView(context: Context) : FrameLayout(context) {
    internal val output = SubtitleView(context)
    private val measureHelper = MeasureHelper()
    private var videoWidth = 0
    private var videoHeight = 0
    private var screenScale = VideoView.SCREEN_SCALE_DEFAULT

    init {
        isClickable = false
        isFocusable = false
        output.isClickable = false
        addView(output)
    }

    fun setCues(cues: List<Cue>) = output.setCues(cues)

    fun clear() = output.clearCues()

    fun setVideoGeometry(width: Int, height: Int, scale: Int) {
        if (videoWidth == width && videoHeight == height && screenScale == scale) return
        videoWidth = width
        videoHeight = height
        screenScale = scale
        measureHelper.setVideoSize(width, height)
        measureHelper.setScreenScale(scale)
        requestLayout()
    }

    fun setSubtitleSize(size: Int) = output.setTextSizeScale(size / 24f)

    fun setSubtitlePosition(level: Int) {
        // Default preserves positions authored into PGS and ASS cues.
        output.setBottomPosition(when (level) { 1 -> .78f; 2 -> .60f; else -> 0f })
    }

    fun setSubtitleStyle(color: Int, stroke: Boolean) {
        output.setStyle(CaptionStyleCompat(color, Color.TRANSPARENT, Color.TRANSPARENT,
            if (stroke) CaptionStyleCompat.EDGE_TYPE_OUTLINE else CaptionStyleCompat.EDGE_TYPE_NONE,
            Color.BLACK, null))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)
        val size = if (screenScale == VideoView.SCREEN_SCALE_MATCH_PARENT) intArrayOf(width, height)
            else measureHelper.doMeasure(widthMeasureSpec, heightMeasureSpec)
        output.measure(MeasureSpec.makeMeasureSpec(size[0], MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(size[1], MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val x = (width - output.measuredWidth) / 2
        val y = (height - output.measuredHeight) / 2
        output.layout(x, y, x + output.measuredWidth, y + output.measuredHeight)
    }
}
