package com.github.tvbox.osc.mobile.ui.trailer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.player.PlayerSession
import com.github.tvbox.osc.mobile.ui.player.formatTime
import xyz.doikki.videoplayer.player.VideoView
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrailerTimeline(
    session: PlayerSession, fallbackSeconds: Int?, enabled: Boolean, onScrub: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val duration = session.duration.takeIf { it > 0 } ?: ((fallbackSeconds ?: 0) * 1000L)
    val seekable = enabled && session.duration > 0 && session.videoView.isSeekable
    var dragged by remember(session, seekable) { mutableStateOf<Float?>(null) }
    val scrub by rememberUpdatedState(onScrub)
    DisposableEffect(session, seekable) { onDispose { scrub(false) } }
    val elapsed = if (session.playState == VideoView.STATE_PLAYBACK_COMPLETED) duration else session.position.coerceIn(0, duration)
    val fraction = dragged ?: if (duration > 0) elapsed.toFloat() / duration else 0f
    val shownMs = dragged?.let { (duration * it).roundToLong() } ?: elapsed
    val played = MaterialTheme.colorScheme.primary
    val ink = if (seekable) played else played.copy(alpha = .48f)
    val elapsedText = formatTime(shownMs)
    val totalText = if (duration > 0) formatTime(duration) else "--:--"
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TimeLabel(elapsedText, if (dragged != null) played else Color.White)
        // material3 1.5 起 Slider 只接受 state 版本；播放时钟推进时同步回滑块，拖动期间两者同一值。
        val sliderState = rememberSliderState(fraction, 0, 0f..1f)
        SideEffect { if (sliderState.value != fraction) sliderState.value = fraction }
        Slider(
            state = sliderState, onValueChange = { dragged = it; scrub(true) },
            onValueChangeFinished = {
                dragged?.let { session.seekTo((duration * it).roundToLong()) }
                dragged = null
                scrub(false)
            }, enabled = seekable,
            modifier = Modifier.weight(1f).height(48.dp).semantics {
                contentDescription = "播放进度"
                stateDescription = "$elapsedText / $totalText"
            },
            thumb = {
                Box(Modifier.size(if (dragged == null) 11.dp else 16.dp).shadow(3.dp, CircleShape).background(ink, CircleShape))
            },
            track = { slider ->
                Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                    val cy = size.height / 2
                    fun segment(end: Float, color: Color) {
                        if (end > 0f) drawLine(color, Offset(0f, cy), Offset(size.width * end.coerceIn(0f, 1f), cy), size.height, StrokeCap.Round)
                    }
                    segment(1f, Color.White.copy(alpha = .18f))
                    segment(session.buffered / 100f, Color.White.copy(alpha = .42f))
                    segment(slider.value, ink)
                }
            },
        )
        TimeLabel(totalText, Color.White.copy(alpha = .72f))
    }
}

@Composable
private fun TimeLabel(text: String, color: Color) {
    Text(text, color = color, maxLines = 1, style = TextStyle(fontSize = 12.sp, fontFeatureSettings = "tnum"))
}
