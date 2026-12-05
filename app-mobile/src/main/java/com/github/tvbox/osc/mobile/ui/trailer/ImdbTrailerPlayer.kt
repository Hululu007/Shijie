package com.github.tvbox.osc.mobile.ui.trailer

import android.os.SystemClock
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withStarted
import com.github.tvbox.osc.mobile.data.PlayRequest
import com.github.tvbox.osc.mobile.tmdb.ImdbTrailer
import com.github.tvbox.osc.mobile.tmdb.ImdbTrailerSource
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.player.PlaybackPrefs
import com.github.tvbox.osc.mobile.ui.tmdb.PortraitSheetArtwork
import com.github.tvbox.osc.mobile.ui.player.PlayerSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import xyz.doikki.videoplayer.exo.ExoMediaPlayer
import xyz.doikki.videoplayer.player.AbstractPlayer
import xyz.doikki.videoplayer.player.VideoView

private const val FIRST_FRAME_TIMEOUT_MS = 12_000L

internal enum class TrailerPanel { Quality, Episodes, Volume }

@Composable
internal fun ImdbTrailerPlayer(
    trailers: List<ImdbTrailer>, selected: ImdbTrailer, title: String, artwork: PortraitSheetArtwork,
    onSelect: (ImdbTrailer) -> Unit, onDismiss: () -> Unit,
) {
    var fullscreen by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf<TrailerPanel?>(null) }
    val back = {
        when {
            panel != null -> panel = null
            fullscreen -> fullscreen = false
            else -> onDismiss()
        }
    }
    Dialog(onDismissRequest = back, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val context = LocalContext.current
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        var attempt by remember(selected.videoId) { mutableIntStateOf(0) }
        var muted by remember { mutableStateOf(false) }
        val session = remember(context, lifecycle, selected.videoId, attempt) {
            PlayerSession(context).apply { if (muted) toggleMute() }
        }
        DisposableEffect(session) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> session.onBackground()
                    Lifecycle.Event.ON_START -> session.onForeground()
                    else -> Unit
                }
            }
            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
                session.release()
            }
        }
        TrailerWindow(fullscreen, session.videoAspect)
        val playback = key(session) { trailerPlayback(selected, session, panel) }
        TrailerPlayerLayout(
            session, trailers, selected, title, artwork, fullscreen, panel, playback,
            onSelect = { panel = null; onSelect(it) }, onPanel = { panel = it },
            onFullscreen = { panel = null; fullscreen = !fullscreen }, onDismiss = onDismiss,
            onRetry = { attempt++ }, onMute = { session.toggleMute(); muted = session.muted },
        )
    }
}

@Composable
private fun TrailerWindow(fullscreen: Boolean, aspect: Float) {
    val activity = LocalActivity.current
    val view = LocalView.current
    if (!fullscreen || activity == null) return
    DisposableEffect(activity, view) {
        val previous = activity.requestedOrientation
        val window = (view.parent as? DialogWindowProvider)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = previous
        }
    }
    val orientation = PlaybackPrefs.fullscreenOrientation.requestedOrientation(aspect)
    LaunchedEffect(activity, orientation) { activity.requestedOrientation = orientation }
}

internal data class TrailerPlaybackState(
    val sources: List<ImdbTrailerSource>, val index: Int, val error: String?, val selectQuality: (Int) -> Unit,
)

@Composable
private fun trailerPlayback(
    trailer: ImdbTrailer, session: PlayerSession, panel: TrailerPanel?,
): TrailerPlaybackState {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var sources by remember { mutableStateOf(emptyList<ImdbTrailerSource>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var index by remember { mutableIntStateOf(-1) }
    val tried = remember { mutableSetOf<Int>() }
    var needOnline by remember { mutableStateOf(false) }
    var onlineFinished by remember { mutableStateOf(false) }

    LaunchedEffect(session, trailer) {
        try {
            sources = trailer.playableSources(context)
            index = TrailerQuality.orderedIndices(trailer.videoId, sources).firstOrNull() ?: -1
            if (index < 0) error = "暂无可播放的预告片"
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = "预告片片源获取失败"
        }
    }
    LaunchedEffect(panel, sources.firstOrNull()) {
        if (panel == TrailerPanel.Quality && sources.firstOrNull()?.cacheOnly == true) needOnline = true
    }
    LaunchedEffect(needOnline) {
        if (!needOnline) return@LaunchedEffect
        try {
            sources = (sources + trailer.playableSources(context, allowCached = false)).distinct()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The complete offline copies are still playable.
        } finally {
            onlineFinished = true
        }
    }
    LaunchedEffect(index) {
        val source = sources.getOrNull(index) ?: return@LaunchedEffect
        tried.add(index)
        val request = PlayRequest(title = trailer.title, url = source.url, headers = source.playerHeaders(),
            poster = trailer.thumbnailUrl.orEmpty(), isLive = false, historyApi = "imdb-trailer")
        val terminal = playUntilTerminal(session, lifecycle, start = { session.play(request) }) { height ->
            TrailerQuality.onFirstFrame(trailer.videoId, source, height)
            TmdbStore.recordWatchedTrailer(trailer.titleId, trailer.videoId)
        }
        if (terminal == VideoView.STATE_PLAYBACK_COMPLETED) return@LaunchedEffect
        if (terminal == VideoView.STATE_IDLE) {
            error = session.message.ifBlank { "预告片无法起播" }
            return@LaunchedEffect
        }
        session.stopForSwitch()
        fun nextSource() = TrailerQuality.orderedIndices(trailer.videoId, sources).firstOrNull { it !in tried }
        var next = nextSource()
        if (next == null && source.cacheOnly) {
            needOnline = true
            snapshotFlow { onlineFinished }.first { it }
            next = nextSource()
        }
        if (next == null) error = "预告片播放失败" else index = next
    }
    return TrailerPlaybackState(sources, index, error) { choice ->
        if (choice != index && choice in sources.indices) {
            tried.clear()
            error = null
            index = choice
        }
    }
}

/** Runs inside the session owner's Main.immediate context. */
private suspend fun playUntilTerminal(
    session: PlayerSession,
    lifecycle: Lifecycle,
    start: () -> Unit,
    onFirstFrame: (Int) -> Unit,
): Int {
    try {
        lifecycle.withStarted(start)
        if (session.playState == VideoView.STATE_IDLE) return VideoView.STATE_IDLE
        return coroutineScope {
            var timedOut by mutableStateOf(false)
            val watchdog = launch {
                var remaining = FIRST_FRAME_TIMEOUT_MS
                lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    val foregroundSince = SystemClock.elapsedRealtime()
                    try {
                        delay(remaining)
                        timedOut = true
                    } finally {
                        remaining -= SystemClock.elapsedRealtime() - foregroundSince
                    }
                }
            }
            val view = session.videoView
            var observed: AbstractPlayer? = null
            var renderingStarted = false
            var rendered = false
            fun confirmFrame() {
                val size = view.videoSize
                if (!rendered && renderingStarted && size[0] > 0 && size[1] > 0) {
                    rendered = true
                    watchdog.cancel()
                    onFirstFrame(size[1])
                }
            }
            fun observeDecoder() {
                val decoder = view.mediaPlayer ?: return
                if (decoder !== observed) {
                    observed = decoder
                    renderingStarted = false
                    // Forward every host event. PLAYING alone can also come from resume before a frame.
                    decoder.setPlayerEventListener(object : AbstractPlayer.PlayerEventListener by view {
                        override fun onInfo(what: Int, extra: Int) {
                            view.onInfo(what, extra)
                            if (what == AbstractPlayer.MEDIA_INFO_RENDERING_START && view.mediaPlayer === decoder) {
                                renderingStarted = true
                                confirmFrame()
                            }
                        }

                        override fun onVideoSizeChanged(width: Int, height: Int) {
                            view.onVideoSizeChanged(width, height)
                            if (view.mediaPlayer === decoder) confirmFrame()
                        }
                    })
                }
                if (session.engine != 1 && (decoder as? ExoMediaPlayer)?.hasRenderedFirstFrame() == true) {
                    renderingStarted = true
                }
                confirmFrame()
            }
            try {
                observeDecoder()
                val (terminal, _) = snapshotFlow { session.playState to timedOut }.onEach { (state, _) ->
                    observeDecoder()
                    // A decoder can start after the host already handled ON_STOP.
                    if ((state == VideoView.STATE_PLAYING || state == VideoView.STATE_BUFFERED) &&
                        !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                        session.onBackground()
                    }
                }.first { (state, expired) ->
                    (expired && !rendered) || state == VideoView.STATE_ERROR || state == VideoView.STATE_PLAYBACK_COMPLETED
                }
                if (rendered && terminal == VideoView.STATE_PLAYBACK_COMPLETED) terminal else VideoView.STATE_ERROR
            } finally {
                watchdog.cancel()
                observed?.let { decoder ->
                    if (view.mediaPlayer === decoder) decoder.setPlayerEventListener(view)
                }
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        session.videoView.onError() // Allow release of a decoder that failed before PREPARING.
        return VideoView.STATE_ERROR
    }
}
