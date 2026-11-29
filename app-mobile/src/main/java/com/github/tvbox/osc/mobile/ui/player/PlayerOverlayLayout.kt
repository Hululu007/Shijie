package com.github.tvbox.osc.mobile.ui.player

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize

/** All coordinates are relative to the same safe area, including in an embedded player. */
internal fun playerTooltipPosition(anchor: IntRect, available: IntSize, bubble: IntSize, gap: Int): IntOffset {
    val maxX = (available.width - bubble.width).coerceAtLeast(0)
    val maxY = (available.height - bubble.height).coerceAtLeast(0)
    val below = anchor.bottom + gap
    val above = anchor.top - gap - bubble.height
    val y = if (below <= maxY) below else above
    return IntOffset((anchor.center.x - bubble.width / 2).coerceIn(0, maxX), y.coerceIn(0, maxY))
}

/** The bottom-progress preference also applies after the playback controls disappear. */
internal fun showPlayerMiniProgress(mode: Int, fullscreen: Boolean, controlsVisible: Boolean, pip: Boolean, duration: Long): Boolean =
    !controlsVisible && !pip && duration > 0 && (mode == 0 || mode == 1 && !fullscreen)
