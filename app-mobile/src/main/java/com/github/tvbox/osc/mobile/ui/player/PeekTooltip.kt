package com.github.tvbox.osc.mobile.ui.player

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/**
 * 长按控件显示标题气泡，PeekPro 的 Tooltip 同款逻辑：
 * 长按按钮 400ms 出提示，按住保持、抬手消失，且不触发按钮自身的点击。
 */
internal object PeekTooltipState {
    var visible by mutableStateOf(false)
    var text by mutableStateOf("")
    var anchor by mutableStateOf(IntOffset.Zero)
    private val handler = Handler(Looper.getMainLooper())
    private val hideTask = Runnable { visible = false }

    fun show(text: String, anchor: IntOffset) {
        if (PeekTooltipState.text == text && visible) {
            handler.removeCallbacks(hideTask)
            handler.postDelayed(hideTask, 1500)
            return
        }
        PeekTooltipState.text = text
        PeekTooltipState.anchor = anchor
        visible = true
        handler.removeCallbacks(hideTask)
        handler.postDelayed(hideTask, 1500)
    }

    fun hide() {
        handler.removeCallbacks(hideTask)
        visible = false
    }
}

/**
 * 给控件按钮加长按标题。
 *
 * 必须走 Initial pass 自实现长按：同节点的 clickable（更内层）会在 Main pass
 * 先消费按下事件，detectTapGestures 看到已消费的按下会直接取消长按。
 * Initial pass 在 clickable 消费之前，能看到干净的按下；长按触发后消费后续事件，
 * 抬起不再引发点击（和 Flutter Tooltip 长按行为一致）。
 */
internal fun Modifier.peekTooltip(label: String): Modifier = composed {
    val density = LocalDensity.current
    var anchorInRoot by remember { mutableStateOf(Offset.Zero) }
    this
        .onGloballyPositioned { coords ->
            anchorInRoot = coords.localToRoot(Offset(coords.size.width / 2f, coords.size.height.toFloat()))
        }
        .pointerInput(label) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var shown = false
                var distance = 0f
                var lastPos = down.position
                val slop = viewConfiguration.touchSlop
                val longPressMs = viewConfiguration.longPressTimeoutMillis
                while (true) {
                    val event = if (shown) {
                        awaitPointerEvent(PointerEventPass.Initial)
                    } else {
                        withTimeoutOrNull(50L) { awaitPointerEvent(PointerEventPass.Initial) }
                    }
                    if (event == null) {
                        // 按住完全不动（鼠标）没有后续事件，靠超时推进判定
                        if (!shown && SystemClock.uptimeMillis() - down.uptimeMillis >= longPressMs) {
                            shown = true
                            PeekTooltipState.show(
                                label,
                                with(density) {
                                    IntOffset(anchorInRoot.x.roundToInt(), anchorInRoot.y.roundToInt())
                                },
                            )
                        }
                        continue
                    }
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null) {
                        if (event.changes.all { !it.pressed }) break
                        continue
                    }
                    if (!change.pressed) {
                        if (shown) {
                            change.consume()
                            PeekTooltipState.hide()
                        }
                        break
                    }
                    distance += (change.position - lastPos).getDistance()
                    lastPos = change.position
                    if (shown) {
                        // 提示期间吃掉事件：按钮点击和手势层长按倍速都不再触发
                        change.consume()
                    } else {
                        if (change.isConsumed || distance > slop) break
                        if (change.uptimeMillis - down.uptimeMillis >= longPressMs) {
                            shown = true
                            PeekTooltipState.show(
                                label,
                                with(density) {
                                    IntOffset(anchorInRoot.x.roundToInt(), anchorInRoot.y.roundToInt())
                                },
                            )
                        }
                    }
                }
            }
        }
}

/** 气泡本体：挂在播放器最上层，锚点在按钮下方居中 */
@Composable
internal fun PeekTooltipOverlay() {
    val visible = PeekTooltipState.visible
    val text = PeekTooltipState.text
    val anchor = PeekTooltipState.anchor
    if (!visible) return
    Text(
        text = text,
        color = Color.White,
        fontSize = 12.sp,
        modifier = Modifier
            .zIndex(5f)
            .offset { IntOffset(anchor.x - 40.dp.roundToPx(), anchor.y + 6.dp.roundToPx()) }
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xE614171B))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}
