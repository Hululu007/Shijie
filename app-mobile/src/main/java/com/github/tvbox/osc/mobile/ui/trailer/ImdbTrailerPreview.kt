package com.github.tvbox.osc.mobile.ui.trailer

import android.content.Context
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.util.Log
import android.util.LruCache
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.github.tvbox.osc.mobile.tmdb.ImdbTrailer
import com.github.tvbox.osc.mobile.tmdb.ImdbTrailerSource
import com.github.tvbox.osc.util.PlayerHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import xyz.doikki.videoplayer.player.AbstractPlayer
import xyz.doikki.videoplayer.player.VideoView
import xyz.doikki.videoplayer.render.RenderViewFactory
import xyz.doikki.videoplayer.render.TextureRenderView

private const val PREVIEW_DWELL_MS = 2_000L
private const val PREVIEW_STALL_MS = 15_000L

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

/**
 * Place over the caller's poster. Set [active] for the visible item while the full player is closed.
 * A preview reports true at its first frame and false when it ends or runs out of sources.
 * Leaving after the first frame also reports false. Inactive siblings never publish playback state.
 */
@Composable
internal fun ImdbTrailerPreview(
    trailer: ImdbTrailer?,
    active: Boolean,
    modifier: Modifier = Modifier,
    onPlayingChanged: (Boolean) -> Unit = {},
) {
    Box(modifier) {
        if (!active) return@Box
        val context = LocalContext.current
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        key(trailer?.titleId, trailer?.videoId, lifecycle, context) {
            val notify by rememberUpdatedState(onPlayingChanged)
            var view by remember { mutableStateOf<VideoView<AbstractPlayer>?>(null) }
            LaunchedEffect(Unit) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    delay(PREVIEW_DWELL_MS)
                    // The effect's dispatcher can be a test worker. Own the decoder and its
                    // synchronous finally on Main, including resumptions after frame/timeout waits.
                    withContext(Dispatchers.Main.immediate) {
                        var announced = false
                        var finished = false
                        try {
                            if (trailer != null) {
                                suspend fun play(sources: List<ImdbTrailerSource>) =
                                    TrailerQuality.orderedIndices(trailer.videoId, sources).any { index ->
                                        val source = sources[index]
                                        playPreviewSource(context, source, { view = it }) { height ->
                                            TrailerQuality.onFirstFrame(trailer.videoId, source, height)
                                            if (!announced) {
                                                announced = true
                                                notify(true)
                                            }
                                        }
                                    }
                                val sources = trailer.playableSources(context)
                                if (!play(sources) && sources.firstOrNull()?.cacheOnly == true) {
                                    play(trailer.playableSources(context, allowCached = false))
                                }
                            }
                            finished = true
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (e: Exception) {
                            Log.w("ImdbTrailerPreview", "Unable to resolve trailer sources", e)
                            finished = true
                        } finally {
                            if (announced || finished) notify(false)
                        }
                    }
                }
            }
            view?.let { player ->
                key(player) { AndroidView(factory = { player }, modifier = Modifier.fillMaxSize()) }
            }
        }
    }
}

/** Returns true only if this source displayed video and reached its natural end. */
private suspend fun playPreviewSource(
    context: Context,
    source: ImdbTrailerSource,
    show: (VideoView<AbstractPlayer>?) -> Unit,
    onFirstFrame: (Int) -> Unit,
): Boolean {
    if (source.cacheOnly && !usesTrailerMediaCache()) return false
    val frame = CompletableDeferred<Boolean>()
    val completion = CompletableDeferred<Boolean>()
    val player = object : VideoView<AbstractPlayer>(context) {
        private var renderingStarted = false

        override fun onInfo(what: Int, extra: Int) {
            super.onInfo(what, extra)
            if (what == AbstractPlayer.MEDIA_INFO_RENDERING_START) {
                renderingStarted = true
                if (videoSize[0] > 0 && videoSize[1] > 0) frame.complete(true)
            }
        }

        override fun onVideoSizeChanged(width: Int, height: Int) {
            super.onVideoSizeChanged(width, height)
            if (renderingStarted && width > 0 && height > 0) frame.complete(true)
        }
    }
    try {
        PlayerHelper.updateCfg(player)
        player.setRenderViewFactory(object : RenderViewFactory() {
            override fun createRenderView(context: Context) = TextureRenderView(context).apply {
                // Callers can keep the whole layer at alpha zero until the first frame.
                // Give the decoder its output before TextureView's first draw. Android skips
                // the availability callback for an explicitly supplied SurfaceTexture.
                setOpaque(false)
                val output = SurfaceTexture(false)
                setSurfaceTexture(output)
                onSurfaceTextureAvailable(output, width, height)
            }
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
                }
            }
        })
        player.setUrl(source.url, source.playerHeaders())
        show(player)
        player.start()
        if (withTimeoutOrNull(PREVIEW_STALL_MS) { frame.await() } != true) return false
        player.alpha = 1f
        onFirstFrame(player.videoSize[1])
        // A stalled decoder can keep a carousel waiting even after it delivered its first frame.
        var lastPosition = player.currentPosition
        while (true) {
            withTimeoutOrNull(PREVIEW_STALL_MS) { completion.await() }?.let { return it }
            val position = player.currentPosition
            if (position <= lastPosition) return false
            lastPosition = position
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (e: Exception) {
        player.onError() // release() also cleans up a partially initialized decoder.
        Log.w("ImdbTrailerPreview", "Unable to play trailer source", e)
        return false
    } finally {
        show(null)
        player.clearOnStateChangeListeners()
        player.release()
    }
}
