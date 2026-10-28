package com.github.tvbox.osc.mobile.ui.live

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.tvbox.osc.bean.LivePlayerManager
import com.github.tvbox.osc.player.MyVideoView
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import xyz.doikki.videoplayer.player.VideoView

/** 画面比例，顺序与 TV 端 LiveSettingGroup「画面比例」一致（VideoView.SCREEN_SCALE_*） */
val LiveScaleLabels = listOf("默认", "16:9", "4:3", "填充", "原始", "裁剪")

/** 解码，顺序与 TV 端 LivePlayerManager.changeLivePlayerType 一致 */
val LiveDecoderLabels = listOf("IJK 硬解", "IJK 软解", "EXO")

/** 超时换源，LIVE_CONNECT_TIMEOUT 0..5 → 5s..30s */
val LiveTimeoutLabels = listOf("5s", "10s", "15s", "20s", "25s", "30s")

/**
 * 直播播放器：只包一层 MyVideoView，内核配置走 TV 端 LivePlayerManager，
 * 起播 / 复用 / 超时换源判定与 LivePlayActivity.playChannel + playStateChanged 同款。
 */
class LivePlayer(context: Context) {
    val host = FrameLayout(context)
    val videoView = MyVideoView(context)
    private val manager = LivePlayerManager()
    private val main = Handler(Looper.getMainLooper())

    var playState by mutableIntStateOf(VideoView.STATE_IDLE)
        private set
    var playing by mutableStateOf(false)
        private set
    var position by mutableLongStateOf(0L)
        private set
    var duration by mutableLongStateOf(0L)
        private set
    var tcpSpeed by mutableLongStateOf(0L)
        private set
    var videoSize by mutableStateOf("")
        private set
    var videoAspect by mutableFloatStateOf(0f)
        private set
    var decoder by mutableIntStateOf(2)
        private set
    var scale by mutableIntStateOf(Hawk.get(HawkConfig.LIVE_PLAY_SCALE, 0))
        private set
    var speed by mutableFloatStateOf(1f)
        private set

    /** 卡在准备/缓冲超时，或出错后 3.5s：交给页面换线 */
    var onStall: (() -> Unit)? = null
    /** 真正出画面了 */
    var onStarted: (() -> Unit)? = null

    private var url = ""
    private var headers: Map<String, String> = emptyMap()
    private var released = false

    private val stall = Runnable { onStall?.invoke() }
    private val ticker = object : Runnable {
        override fun run() {
            position = videoView.currentPosition.coerceAtLeast(0L)
            duration = videoView.duration.coerceAtLeast(0L)
            tcpSpeed = videoView.tcpSpeed.coerceAtLeast(0L)
            syncSize()
            if (!released) main.postDelayed(this, 1000)
        }
    }

    init {
        host.setBackgroundColor(android.graphics.Color.BLACK)
        host.addView(videoView, FrameLayout.LayoutParams(-1, -1))
        videoView.setProgressManager(null)
        normalizePlayType()
        manager.init(videoView)
        decoder = manager.livePlayerType
        scale = manager.livePlayerScale
        videoView.addOnStateChangeListener(object : VideoView.OnStateChangeListener {
            override fun onPlayerStateChanged(playerState: Int) = Unit

            override fun onPlayStateChanged(state: Int) {
                playState = state
                playing = state == VideoView.STATE_PLAYING ||
                    (state == VideoView.STATE_BUFFERED && videoView.isPlaying)
                main.removeCallbacks(stall)
                when (state) {
                    VideoView.STATE_PREPARED, VideoView.STATE_BUFFERED, VideoView.STATE_PLAYING -> {
                        syncSize()
                        if (state != VideoView.STATE_PREPARED) onStarted?.invoke()
                    }
                    VideoView.STATE_ERROR, VideoView.STATE_PLAYBACK_COMPLETED ->
                        main.postDelayed(stall, 3500)
                    VideoView.STATE_PREPARING, VideoView.STATE_BUFFERING ->
                        main.postDelayed(stall, (Hawk.get(HawkConfig.LIVE_CONNECT_TIMEOUT, 1) + 1) * 5000L)
                }
            }
        })
        main.post(ticker)
    }

    /** 同内核且播放器已建立时只换地址重播（exo 保留上一帧，切台不黑屏） */
    fun play(url: String, headers: Map<String, String>) {
        if (released) return
        this.url = url
        this.headers = headers
        videoSize = ""
        videoAspect = 0f
        main.removeCallbacks(stall)
        val header = HashMap(headers).takeIf { it.isNotEmpty() }
        if (videoView.currentPlayState != VideoView.STATE_IDLE) {
            videoView.setUrl(url, header)
            videoView.replay(true)
        } else {
            videoView.setUrl(url, header)
            videoView.start()
        }
        videoView.setSpeed(speed)
    }

    /** TV 端 switchLivePlayerAndReplay：ijk/exo 互换后重播同一地址 */
    fun switchDecoderAndReplay(): Boolean {
        if (url.isBlank()) return false
        videoView.release()
        if (!manager.switchLivePlayer(videoView)) return false
        decoder = manager.livePlayerType
        videoView.setUrl(url, HashMap(headers).takeIf { it.isNotEmpty() })
        videoView.start()
        return true
    }

    fun changeDecoder(index: Int) {
        if (index == decoder) return
        videoView.release()
        manager.changeLivePlayerType(videoView, index)
        decoder = manager.livePlayerType
        if (url.isNotBlank()) {
            videoView.setUrl(url, HashMap(headers).takeIf { it.isNotEmpty() })
            videoView.start()
        }
    }

    fun changeScale(index: Int) {
        manager.changeLivePlayerScale(videoView, index)
        scale = index
    }

    fun changeSpeed(value: Float) {
        speed = value
        videoView.setSpeed(value)
    }

    fun togglePlay() {
        if (videoView.isPlaying) videoView.pause() else videoView.start()
    }

    fun pause() {
        if (videoView.isPlaying) videoView.pause()
    }

    fun resume() {
        if (!videoView.isPlaying && videoView.currentPlayState != VideoView.STATE_IDLE) videoView.start()
    }

    /** 换源时彻底停掉，旧画面和声音都不留 */
    fun stop() {
        main.removeCallbacks(stall)
        url = ""
        headers = emptyMap()
        videoSize = ""
        videoAspect = 0f
        if (videoView.currentPlayState != VideoView.STATE_IDLE) videoView.release()
    }

    fun seekTo(ms: Long) {
        val target = if (duration > 0) ms.coerceIn(0L, duration) else ms
        videoView.seekTo(target)
        position = target
    }

    /** 直播配置里的 playerType 在每次加载后才确定，加载完重新套一次内核配置 */
    fun applyConfig() {
        if (released) return
        videoView.release()
        normalizePlayType()
        manager.init(videoView)
        decoder = manager.livePlayerType
        scale = manager.livePlayerScale
    }

    /** 配置里的 playerType 会被 core 以字符串写入，LivePlayerManager 按 Integer 读 */
    private fun normalizePlayType() {
        val raw: Any? = runCatching { Hawk.get<Any>(HawkConfig.LIVE_PLAY_TYPE) }.getOrNull()
        val value = when (raw) {
            is Number -> return
            is String -> raw.trim().toIntOrNull()
            else -> null
        } ?: Hawk.get(HawkConfig.PLAY_TYPE, 2)
        Hawk.put(HawkConfig.LIVE_PLAY_TYPE, value)
    }

    fun release() {
        released = true
        onStall = null
        onStarted = null
        main.removeCallbacksAndMessages(null)
        videoView.release()
    }

    private fun syncSize() {
        val size = videoView.videoSize ?: return
        if (size.size >= 2 && size[0] > 0 && size[1] > 0) {
            videoSize = "${size[0]}×${size[1]}"
            videoAspect = size[0].toFloat() / size[1]
        }
    }
}
