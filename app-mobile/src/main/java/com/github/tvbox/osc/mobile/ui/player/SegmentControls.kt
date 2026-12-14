package com.github.tvbox.osc.mobile.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.Segment

internal val PlayerSession.visibleSegments get() = segments.filter {
    when (it.kind) {
        "intro" -> skipIntro == 0
        "next", "credits", "bonus" -> skipOutro == 0
        else -> true
    }
}

internal fun DrawScope.drawSegments(parts: List<Segment>, total: Long, center: Float) {
    if (total <= 0) return
    parts.forEach { part ->
        val color = part.tint
        val start = size.width * part.start / total
        val end = size.width * part.end / total
        drawLine(color, Offset(start, center), Offset(end, center), 4.dp.toPx(), StrokeCap.Round)
        drawCircle(Color.White, 1.5.dp.toPx(), Offset(start, center))
    }
}

private val Segment.tint get() = when (kind) {
    "recap" -> Color(0xFF58ADFF)
    "intro" -> Color(0xFFFFAB48)
    "preview" -> Color(0xFF50D997)
    else -> Color(0xFFBC91FF)
}

@Composable
internal fun rememberSegmentAction(
    session: PlayerSession, hasNext: Boolean, onNext: () -> Unit, visible: Boolean
): (@Composable () -> Unit)? {
    val back = session.undoPosition
    val part = if (back != null) session.undoSegment else session.visibleSegments.firstOrNull {
        it != session.dismissedSegment && session.position in it.start until it.end &&
            (it.kind != "next" || hasNext)
    }
    if (part == null) return null
    val next by rememberUpdatedState(onNext)
    val progress = remember(session, part, back) { mutableFloatStateOf(0f) }
    val countdown = back == null && session.canCountDown(part)
    val running = visible && countdown && session.playing
    LaunchedEffect(countdown) {
        if (!countdown) progress.floatValue = 0f
    }
    LaunchedEffect(session, part, running) {
        if (!running) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (progress.floatValue < 1f) {
            val now = withFrameNanos { it }
            progress.floatValue = (progress.floatValue + (now - previous).coerceAtMost(100000000L) / 5e9f).coerceAtMost(1f)
            previous = now
        }
        session.handleSegment(part, next, automatic = true)
    }
    if (!visible) return null
    return {
        GlassCapsule(height = 30.dp) {
            Row(
                Modifier.fillMaxHeight().drawBehind {
                    if (countdown) drawRect(part.tint.copy(alpha = .36f), size = size.copy(width = size.width * progress.floatValue))
                }.clickable {
                    if (back != null) session.seekTo(back) else session.handleSegment(part, next)
                }.padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(if (back != null) Icons.Rounded.Undo else Icons.Rounded.SkipNext,
                    if (back != null) "撤销" else if (part.kind == "next") "下一集" else "跳过",
                    Modifier.size(16.dp), tint = part.tint)
                Text(if (back != null) "撤销" else part.label, color = Color.White,
                    fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
            if (back == null) {
                Box(Modifier.width(1.dp).height(14.dp).background(Color.White.copy(alpha = .24f)))
                Box(Modifier.size(32.dp, 30.dp).clickable { session.dismissSegment(part) },
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, "取消跳过" + part.label, Modifier.size(15.dp), tint = Color.White)
                }
            }
        }
    }
}
