package com.github.tvbox.osc.mobile.ui.trailer

import android.content.Context
import android.graphics.Color
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.github.tvbox.osc.mobile.tmdb.ImdbTrailer
import com.github.tvbox.osc.mobile.tmdb.ImdbTrailerSource
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.util.PlayerHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import xyz.doikki.videoplayer.player.AbstractPlayer
import xyz.doikki.videoplayer.player.VideoView
import xyz.doikki.videoplayer.render.RenderViewFactory

private const val PREVIEW_DWELL_MS = 1_500L
private const val PREVIEW_STALL_MS = 15_000L
private const val PREVIEW_CROP_SCAN_MS = 8_000L
private const val PREVIEW_FADE_MS = 280L

internal object TrailerQuality {
    private val playedHeights = LruCache<String, Int>(128)

    fun onFirstFrame(videoId: String, source: ImdbTrailerSource, decodedHeight: Int) {
        val height = source.height ?: decodedHeight
        if (height > 0) playedHeights.put(videoId, height)
    }

    fun orderedIndices(videoId: String, sources: List<ImdbTrailerSource>): List<Int> {
        val played = playedHeights.get(videoId)
        return sources.indices.sortedWith(compareBy<Int> { index ->
            val source = sources[index]
            when {
                played != null && source.height == played -> 0
                source.cacheOnly -> 1 // Complete offline files may have no advertised height.
                source.height == 480 -> 2
                source.height == 720 -> 3
                else -> 4
            }
        }.thenBy { index -> sources[index].height?.let { kotlin.math.abs(it - 480) } ?: Int.MAX_VALUE })
    }
}

/** The caller keys the poster slot. Its dwell time starts when it becomes active, even if the list is still loading. */
@Composable
internal fun ImdbTrailerPreview(
    trailer: ImdbTrailer?, active: Boolean, modifier: Modifier = Modifier,
    muted: Boolean = true, onFrameVisible: (Boolean) -> Unit = {}, onFinished: () -> Unit = {},
    paused: Boolean = false, fadeIn: Boolean = true,
) {
    if (!active || !TmdbStore.trailerAutoplayEnabled) return
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentMuted by rememberUpdatedState(muted)
    val currentFadeIn by rememberUpdatedState(fadeIn)
    val currentTrailer by rememberUpdatedState(trailer)
    val frameVisible by rememberUpdatedState(onFrameVisible)
    val finished by rememberUpdatedState(onFinished)
    val playbackActive = remember { MutableStateFlow(!paused) }
    SideEffect { playbackActive.value = !paused }
    var view by remember { mutableStateOf<VideoView<AbstractPlayer>?>(null) }
    var showingFrame by remember { mutableStateOf(false) }
    LaunchedEffect(muted, showingFrame, view, paused) { view?.setMute(!showingFrame || muted || paused) }
    LaunchedEffect(context, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val dwell = launch {
                // Only a continuously visible poster starts a new preview. Resuming an
                // existing decoder never re-enters this dwell or resolves its URL again.
                do {
                    playbackActive.first { it }
                } while (withTimeoutOrNull(PREVIEW_DWELL_MS) { playbackActive.first { !it } } != null)
            }
            snapshotFlow { currentTrailer }.collectLatest { clip ->
                if (clip == null) return@collectLatest
                try {
                    suspend fun play(sources: List<ImdbTrailerSource>) =
                        TrailerQuality.orderedIndices(clip.videoId, sources).any { index ->
                            val source = sources[index]
                            try {
                                playPreviewSource(context, source, playbackActive, { view = it }, { currentFadeIn }) { height ->
                                    TrailerQuality.onFirstFrame(clip.videoId, source, height)
                                    showingFrame = true
                                    view?.setMute(currentMuted || !playbackActive.value)
                                    frameVisible(true)
                                }
                            } finally {
                                showingFrame = false
                                frameVisible(false)
                            }
                        }
                    dwell.join()
                    playbackActive.first { it }
                    val sources = clip.playableSources(context)
                    withContext(Dispatchers.Main.immediate) {
                        if (!play(sources) && sources.firstOrNull()?.cacheOnly == true) {
                            play(clip.playableSources(context, allowCached = false))
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    Log.w("ImdbTrailerPreview", "Unable to resolve trailer sources", e)
                }
                finished()
            }
        }
    }
    Box(modifier.clipToBounds()) {
        view?.let { player -> key(player) { AndroidView(factory = { player }, modifier = Modifier.fillMaxSize()) } }
    }
}

/** Returns true only if this source displayed video and reached its natural end. */
private suspend fun playPreviewSource(
    context: Context,
    source: ImdbTrailerSource,
    playbackActive: StateFlow<Boolean>,
    show: (VideoView<AbstractPlayer>?) -> Unit,
    fadeIn: () -> Boolean,
    onFirstFrame: (Int) -> Unit,
): Boolean = coroutineScope {
    if (source.cacheOnly && !usesTrailerMediaCache()) return@coroutineScope false
    playbackActive.first { it }
    val frame = CompletableDeferred<Boolean>()
    val completion = CompletableDeferred<Boolean>()
    var renderView: TrailerPreviewRenderView? = null
    val player = object : VideoView<AbstractPlayer>(context) {
        private var renderingStarted = false

        override fun onPrepared() {
            super.onPrepared()
            if (!playbackActive.value) mMediaPlayer?.pause()
        }

        override fun onInfo(what: Int, extra: Int) {
            super.onInfo(what, extra)
            if (what == AbstractPlayer.MEDIA_INFO_RENDERING_START) {
                renderingStarted = true
                if (videoSize[0] > 0 && videoSize[1] > 0) frame.complete(true)
                if (!playbackActive.value) pause()
            }
        }

        override fun onVideoSizeChanged(width: Int, height: Int) {
            super.onVideoSizeChanged(width, height)
            if (renderingStarted && width > 0 && height > 0) frame.complete(true)
        }
    }
    var playbackControl: kotlinx.coroutines.Job? = null
    try {
        PlayerHelper.updateCfg(player)
        player.setRenderViewFactory(object : RenderViewFactory() {
            override fun createRenderView(context: Context) = TrailerPreviewRenderView(context).also { renderView = it }
        })
        player.alpha = 0f
        player.setPlayerBackgroundColor(Color.TRANSPARENT)
        player.setScreenScaleType(VideoView.SCREEN_SCALE_CENTER_CROP)
        player.setProgressManager(null)
        player.setEnableAudioFocus(false)
        player.setMute(true)
        player.setLooping(false)
        player.addOnStateChangeListener(object : VideoView.OnStateChangeListener {
            override fun onPlayerStateChanged(state: Int) = Unit

            override fun onPlayStateChanged(state: Int) {
                if (state == VideoView.STATE_ERROR || state == VideoView.STATE_PLAYBACK_COMPLETED) {
                    frame.complete(false)
                    completion.complete(state == VideoView.STATE_PLAYBACK_COMPLETED)
                    renderView?.finishCropScan()
                }
            }
        })
        player.setUrl(source.url, source.playerHeaders())
        show(player)
        player.start()
        playbackControl = launch {
            playbackActive.collect { playing -> if (playing) player.resume() else player.pause() }
        }
        if (awaitPreviewResult(frame, playbackActive) != true) return@coroutineScope false
        // TextureView needs to draw to deliver samples. Keep the poster visible until
        // the crop has been locked, including when the opening logo delays detection.
        player.alpha = .01f
        renderView?.let { render ->
            awaitPreviewResult(render.cropReady, playbackActive, PREVIEW_CROP_SCAN_MS)
            render.finishCropScan()
        }
        playbackActive.first { it }
        if (completion.isCompleted) return@coroutineScope false
        if (fadeIn()) player.animate().alpha(1f).setDuration(PREVIEW_FADE_MS).start()
        else player.alpha = 1f
        onFirstFrame(player.videoSize[1])
        // A stalled decoder can keep a carousel waiting even after it delivered its first frame.
        var lastPosition = player.currentPosition
        while (!completion.isCompleted) {
            awaitPreviewResult(completion, playbackActive)?.let { return@coroutineScope it }
            val position = player.currentPosition
            if (position <= lastPosition) return@coroutineScope false
            lastPosition = position
        }
        completion.await()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (e: Exception) {
        player.onError() // release() also cleans up a partially initialized decoder.
        Log.w("ImdbTrailerPreview", "Unable to play trailer source", e)
        return@coroutineScope false
    } finally {
        playbackControl?.cancel()
        player.animate().cancel()
        show(null)
        player.clearOnStateChangeListeners()
        player.release()
    }
}

/** Paused time must not count as a failed or stalled stream. */
private suspend fun <T> awaitPreviewResult(
    result: Deferred<T>, playbackActive: StateFlow<Boolean>, timeoutMs: Long = PREVIEW_STALL_MS,
): T? {
    var elapsed = 0L
    while (elapsed < timeoutMs) {
        if (result.isCompleted) return result.await()
        playbackActive.first { it }
        val start = SystemClock.elapsedRealtime()
        withTimeoutOrNull(200) { result.await() }?.let { return it }
        if (playbackActive.value) elapsed += SystemClock.elapsedRealtime() - start
    }
    return null
}
