package com.github.tvbox.osc.mobile.ui.trailer

import android.content.res.Configuration
import android.os.SystemClock
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withStarted
import com.github.tvbox.osc.mobile.data.PlayRequest
import com.github.tvbox.osc.mobile.data.QualityItem
import com.github.tvbox.osc.mobile.tmdb.ImdbTrailer
import com.github.tvbox.osc.mobile.tmdb.ImdbTrailerSource
import com.github.tvbox.osc.mobile.ui.player.FullscreenOrientation
import com.github.tvbox.osc.mobile.ui.player.PlaybackPrefs
import com.github.tvbox.osc.mobile.ui.player.PlayerHost
import com.github.tvbox.osc.mobile.ui.player.PlayerSession
import com.github.tvbox.osc.mobile.ui.player.PlayerSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import xyz.doikki.videoplayer.exo.ExoMediaPlayer
import xyz.doikki.videoplayer.player.AbstractPlayer
import xyz.doikki.videoplayer.player.VideoView

private const val FIRST_FRAME_TIMEOUT_MS = 12_000L

@Composable
internal fun ImdbTrailerPlayer(trailer: ImdbTrailer, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val view = LocalView.current
        LaunchedEffect(view) {
            withContext(Dispatchers.Main.immediate) {
                val window = (view.parent as? DialogWindowProvider)?.window ?: return@withContext
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        key(trailer.titleId, trailer.videoId) {
            var attempt by remember { mutableIntStateOf(0) }
            key(attempt) { TrailerContent(trailer, onRetry = { attempt++ }, onDismiss = onDismiss) }
        }
    }
}

@Composable
private fun TrailerContent(trailer: ImdbTrailer, onRetry: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var sources by remember { mutableStateOf(emptyList<ImdbTrailerSource>()) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(context, trailer) {
        try {
            sources = trailer.playableSources(context)
            if (sources.isEmpty()) error = "暂无可播放的预告片"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = "预告片片源获取失败"
        }
    }
    if (sources.isNotEmpty() && error == null) {
        TrailerPlayback(trailer, sources, onFailure = { error = it }, onDismiss = onDismiss)
    } else {
        Box(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing)) {
            IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopStart)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White)
            }
            val message = error
            if (message == null) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = Color.White)
            } else {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(message, color = Color.White)
                    TextButton(onClick = onRetry) { Text("重试", color = Color.White) }
                }
            }
        }
    }
}

@Composable
private fun TrailerPlayback(
    trailer: ImdbTrailer,
    initialSources: List<ImdbTrailerSource>,
    onFailure: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var sources by remember(initialSources) { mutableStateOf(initialSources) }
    var visibleSession by remember(context, lifecycle) { mutableStateOf<PlayerSession?>(null) }
    val hostReady = remember(context, lifecycle) { CompletableDeferred<Unit>() }
    val controls = rememberCoroutineScope { Dispatchers.Main.immediate }
    val fail by rememberUpdatedState(onFailure)
    val dismiss by rememberUpdatedState(onDismiss)
    val title = trailer.title.ifBlank { "预告片" }
    var index by remember(initialSources) {
        mutableIntStateOf(TrailerQuality.orderedIndices(trailer.videoId, initialSources).first())
    }
    val attempted = remember(initialSources) { mutableSetOf<Int>() }
    var remoteLoad by remember(initialSources) { mutableStateOf<Deferred<Unit>?>(null) }
    // Opening the host's quality sheet and exhausting the cache share one online lookup.
    // Appending choices keeps the current index, host and decoder alive.
    fun includeOnlineQualities(): Deferred<Unit>? {
        if (initialSources.none { it.cacheOnly }) return null
        return remoteLoad ?: controls.async {
            val online = try {
                trailer.playableSources(context, allowCached = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            sources = (initialSources + online).distinct()
        }.also { remoteLoad = it }
    }
    var sheet by remember { mutableStateOf(PlayerSheet.None) }
    val qualities = remember(sources) {
        sources.mapIndexed { i, source ->
            val name = source.height?.let { "${it}p" } ?: if (source.cacheOnly) "离线片源 ${i + 1}" else "片源 ${i + 1}"
            QualityItem(name, source.url)
        }
    }
    LaunchedEffect(context, lifecycle, initialSources) {
        withContext(Dispatchers.Main.immediate) {
            val session = PlayerSession(context)
            try {
                visibleSession = session
                hostReady.await()
                var startedIndex: Int? = null
                var previousEngine = session.engine
                snapshotFlow { index to session.engine }
                    .collectLatest { (selectedIndex, engine) ->
                        if (engine != previousEngine) attempted.clear()
                        previousEngine = engine
                        val source = sources[selectedIndex]
                        attempted.add(selectedIndex)
                        if (!(source.cacheOnly && engine == 1)) {
                            val request = PlayRequest(
                                title = title,
                                url = source.url,
                                headers = source.playerHeaders(),
                                poster = trailer.thumbnailUrl.orEmpty(),
                                isLive = false,
                                historyApi = "imdb-trailer",
                            )
                            // PlayerHost already reopens the current request on an engine switch.
                            // Observe that new decoder with a fresh deadline and keep its position.
                            val terminal = playUntilTerminal(session, lifecycle, start = {
                                if (startedIndex != selectedIndex) {
                                    session.play(request)
                                    startedIndex = selectedIndex
                                }
                            }) { height ->
                                TrailerQuality.onFirstFrame(trailer.videoId, source, height)
                            }
                            if (index != selectedIndex) return@collectLatest
                            if (terminal == VideoView.STATE_PLAYBACK_COMPLETED) {
                                dismiss()
                                return@collectLatest
                            }
                            if (terminal == VideoView.STATE_IDLE) {
                                fail(session.message.ifBlank { "预告片无法起播" })
                                return@collectLatest
                            }
                        }
                        session.stopForSwitch()
                        startedIndex = null
                        fun nextSource() = TrailerQuality.orderedIndices(trailer.videoId, sources).firstOrNull {
                            it !in attempted && !(sources[it].cacheOnly && session.engine == 1)
                        }
                        var next = nextSource()
                        if (next == null) {
                            includeOnlineQualities()?.await()
                            if (index != selectedIndex) return@collectLatest
                            next = nextSource()
                        }
                        if (next == null) fail("预告片播放失败") else index = next
                    }
            } finally {
                // collectLatest has cancelled and joined its playback block before we release.
                visibleSession = null
                session.release()
            }
        }
    }
    val session = visibleSession
    if (session == null) {
        Box(Modifier.fillMaxSize().background(Color.Black))
        return
    }
    PlayerHost(
        session = session,
        fullscreen = true,
        poster = trailer.thumbnailUrl.orEmpty(),
        resolving = session.playState == VideoView.STATE_IDLE,
        canPlay = true,
        sources = emptyList(), sourceIndex = 0,
        episodes = emptyList(), episodeIndex = 0, episodeName = "",
        title = title, meta = "",
        hasPrev = false, hasNext = false,
        onPlay = {
            controls.launch {
                if (visibleSession === session && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) session.play()
            }
        },
        onBack = onDismiss,
        onPrev = {}, onNext = {},
        onToggleFullscreen = onDismiss,
        onToggleOrientation = rememberTrailerRotation(session.videoAspect),
        onSelectSource = {}, onSelectEpisode = {},
        qualities = qualities, qualityIndex = index, onSelectQuality = { selected ->
            if (selected != index) {
                attempted.clear()
                index = selected
            }
        },
        sheet = sheet, onOpenSheet = { selected ->
            sheet = selected
            if (selected == PlayerSheet.Episodes) includeOnlineQualities()
        },
        modifier = Modifier.fillMaxSize(),
    )
    // Start only after PlayerHost has installed its lifecycle observer and attached the view.
    SideEffect { hostReady.complete(Unit) }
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

/** The dialog owns its system bars. Restore the calling screen's exact orientation on exit. */
@Composable
private fun rememberTrailerRotation(aspect: Float): () -> Unit {
    val activity = LocalActivity.current ?: return {}
    var orientation by remember { mutableStateOf(PlaybackPrefs.fullscreenOrientation) }
    val requested by rememberUpdatedState(orientation.requestedOrientation(aspect))
    LaunchedEffect(activity) {
        withContext(Dispatchers.Main.immediate) {
            val previous = activity.requestedOrientation
            try {
                snapshotFlow { requested }.collect { activity.requestedOrientation = it }
            } finally {
                activity.requestedOrientation = previous
            }
        }
    }
    return {
        orientation = if (activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) {
            FullscreenOrientation.LANDSCAPE
        } else {
            FullscreenOrientation.PORTRAIT
        }
    }
}
