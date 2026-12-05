package com.github.tvbox.osc.mobile.ui.home.rfw

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.github.tvbox.osc.mobile.tmdb.ImdbTrailer
import com.github.tvbox.osc.mobile.tmdb.ImdbTrailers
import com.github.tvbox.osc.mobile.ui.trailer.ImdbTrailerPreview
import com.github.tvbox.osc.mobile.ui.trailer.preferredForPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull

// 给查询、组件内停留和首帧留出时间。开始播放后由播放器的结束回调放行。
private const val STARTUP_TIMEOUT_MS = 25_000L

/** 宿主可在全屏覆盖层保留首页组合时，暂停底下的轮播和预览。 */
internal val LocalRfwHomeVisible = compositionLocalOf { true }

internal val LocalRfwTrailerPreview = compositionLocalOf<RfwTrailerPreview?> { null }

internal enum class TrailerPhase { Preparing, Playing, Finished }

internal class RfwTrailerPreview {
    var trailer by mutableStateOf<ImdbTrailer?>(null)
    var phase by mutableStateOf(TrailerPhase.Preparing)
        private set

    fun onPlayingChanged(playing: Boolean) {
        if (phase != TrailerPhase.Finished) {
            phase = if (playing) TrailerPhase.Playing else TrailerPhase.Finished
        }
    }

    suspend fun awaitFinished() {
        snapshotFlow { phase }.first { it == TrailerPhase.Finished }
    }
}

@Composable
internal fun trailerWindowActive(): Boolean {
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    return lifecycleState == Lifecycle.State.RESUMED && LocalWindowInfo.current.isWindowFocused
}

@Composable
internal fun rememberTrailerPreview(page: Int?, slide: RfwElement): RfwTrailerPreview? {
    val tmdbId = slide.int("tmdbId") ?: return null
    val isMovie = slide.bool("isMovie") ?: return null
    if (page == null || tmdbId <= 0) return null

    val preview = remember(page, tmdbId, isMovie) { RfwTrailerPreview() }
    val context = LocalContext.current
    if (preview.phase != TrailerPhase.Finished) {
        LaunchedEffect(preview) {
            preview.trailer = try {
                ImdbTrailers.list(tmdbId, isMovie).firstOrNull { it.isNotEmpty() }?.preferredForPreview(context)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (preview.trailer == null) preview.onPlayingChanged(false)
        }
        if (preview.phase == TrailerPhase.Preparing) {
            LaunchedEffect(preview) {
                delay(STARTUP_TIMEOUT_MS)
                if (preview.phase == TrailerPhase.Preparing) preview.onPlayingChanged(false)
            }
        }
    }
    return preview
}

@Composable
internal fun PeekTrailerSlide(element: RfwElement, modifier: Modifier) {
    Box(modifier, propagateMinConstraints = true) {
        // Older themes provide a single poster slot. Built-in layouts place the preview inside their image.
        element.child("poster")?.let { poster ->
            RfwNode(poster)
            RfwPosterPreview(Modifier.matchParentSize())
        }
        // 文案和点击区域始终保留在视频上方；拖动仍由外层 Pager 接管。
        RfwNode(element.child(), Modifier.matchParentSize())
    }
}

@Composable
internal fun RfwPosterPreview(modifier: Modifier) {
    val preview = LocalRfwTrailerPreview.current ?: return
    key(preview) {
        ImdbTrailerPreview(preview.trailer, preview.phase != TrailerPhase.Finished, modifier,
            onFrameVisible = { visible -> if (visible) preview.onPlayingChanged(true) },
            onFinished = { preview.onPlayingChanged(false) })
    }
}
