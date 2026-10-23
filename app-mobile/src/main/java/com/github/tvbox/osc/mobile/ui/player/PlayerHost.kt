package com.github.tvbox.osc.mobile.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.BatteryManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.github.tvbox.osc.mobile.data.Episode
import com.github.tvbox.osc.util.PlayerHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import xyz.doikki.videoplayer.player.VideoView

private const val HIDE_DELAY = 4000L

private val InkPrimary = Color.White.copy(alpha = 0.92f)
private val CircleScrim = Color(0x33000000)
private val PillActiveStart = Color(0xA64FA7FF)
private val PillActiveEnd = Color(0x885A8BFF)
private val GlassFill = Color.White.copy(alpha = 0.10f)
private val GlassLine = Color.White.copy(alpha = 0.16f)

/** 手势期间显示的提示 */
internal data class GestureHud(val icon: ImageVector, val label: String, val progress: Float)

/**
 * 播放器宿主：内嵌和全屏共用同一个 [PlayerSession]，
 * 切全屏只改这块区域的大小，视频不会重建也不会重播。
 *
 * 布局照 PeekPro pro 播放器：顶部两行（时间/网速/电量 + 返回/标题/操作胶囊），
 * 左右悬浮栏，底部进度行 + 详情卡 + 图标组。
 */
@Composable
fun PlayerHost(
    session: PlayerSession,
    fullscreen: Boolean,
    poster: String,
    resolving: Boolean,
    canPlay: Boolean,
    episodes: List<Pair<Int, Episode>>,
    episodeIndex: Int,
    episodeName: String,
    title: String,
    meta: String,
    hasPrev: Boolean,
    hasNext: Boolean,
    onPlay: () -> Unit,
    onBack: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onToggleOrientation: () -> Unit,
    onSelectEpisode: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val started = session.playState != VideoView.STATE_IDLE
    var controls by remember { mutableStateOf(true) }
    var locked by remember { mutableStateOf(false) }
    var hud by remember { mutableStateOf<GestureHud?>(null) }
    var dragging by remember { mutableFloatStateOf(-1f) }
    var sheet by remember { mutableStateOf(PlayerSheet.None) }

    LaunchedEffect(session.playing, controls, dragging, fullscreen, locked) {
        if (session.playing && controls && !locked && dragging < 0f) {
            delay(HIDE_DELAY)
            controls = false
        }
    }
    LaunchedEffect(fullscreen) {
        controls = true
        if (!fullscreen) locked = false
    }
    LaunchedEffect(hud) {
        if (hud != null) {
            delay(900)
            hud = null
        }
    }

    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(
        modifier
            .background(Color.Black)
            .testTag(if (fullscreen) "playerFullscreen" else "playerInline"),
    ) {
        AndroidView(factory = { session.host }, modifier = Modifier.fillMaxSize())

        if (!started) {
            PosterLayer(poster = poster, resolving = resolving, canPlay = canPlay, onPlay = onPlay)
        }

        GestureLayer(
            session = session,
            enabled = started && !locked,
            fullscreen = fullscreen,
            onToggleControls = { controls = !controls },
            onHud = { hud = it },
            onSeekPreview = { dragging = it.toFloat() },
            onSeekCommit = {
                session.seekTo(it)
                dragging = -1f
            },
            onToggleFullscreen = onToggleFullscreen,
        )

        hud?.let { GestureHudView(it) }

        if (started) {
            AnimatedVisibility(visible = controls && !locked, enter = fadeIn(), exit = fadeOut()) {
                if (fullscreen) {
                    FullscreenChrome(
                        session = session,
                        statusTop = statusTop,
                        navBottom = navBottom,
                        dragging = dragging,
                        onDrag = { dragging = it },
                        onSeekCommit = {
                            session.seekTo(it)
                            dragging = -1f
                        },
                        title = title,
                        meta = meta,
                        episodeName = episodeName,
                        onBack = { locked = false; onBack() },
                        onPrev = onPrev,
                        onNext = onNext,
                        hasPrev = hasPrev,
                        hasNext = hasNext,
                        onToggleFullscreen = onToggleFullscreen,
                        onToggleLock = { locked = true; controls = false },
                        onOpen = { sheet = it },
                    )
                } else {
                    InlineChrome(
                        session = session,
                        dragging = dragging,
                        onDrag = { dragging = it },
                        onSeekCommit = {
                            session.seekTo(it)
                            dragging = -1f
                        },
                        title = title,
                        meta = meta,
                        onBack = onBack,
                        onPrev = onPrev,
                        onNext = onNext,
                        hasPrev = hasPrev,
                        hasNext = hasNext,
                        onToggleFullscreen = onToggleFullscreen,
                        onOpen = { sheet = it },
                    )
                }
            }

            if (!controls && !locked) {
                OsdCorners(session = session, fullscreen = fullscreen, statusTop = statusTop)
            }
            if (locked) {
                UnlockPill(
                    onClick = {
                        locked = false
                        controls = true
                    },
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 10.dp),
                )
            }
            if (session.danmakuToast.isNotBlank()) {
                DanmakuToast(
                    text = session.danmakuToast,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = if (fullscreen) navBottom + 96.dp else 84.dp),
                )
            }
        }

        if (session.message.isNotBlank()) {
            Text(
                text = session.message,
                color = Color.White,
                fontSize = 12.sp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = statusTop + 56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }

    // 弹层要压在全屏播放器之上，只有打开时才创建这层，避免空容器挡住控件点击
    if (sheet != PlayerSheet.None) {
        Box(Modifier.fillMaxSize().zIndex(3f)) {
            PlayerSheets(
                sheet = sheet,
                session = session,
                fullscreen = fullscreen,
                episodes = episodes,
                episodeIndex = episodeIndex,
                onSelectEpisode = onSelectEpisode,
                onToggleFullscreen = onToggleFullscreen,
                onToggleLock = { locked = !locked },
                onToggleOrientation = onToggleOrientation,
                onOpenSheet = { sheet = it },
                onDismiss = { sheet = PlayerSheet.None },
            )
        }
    }
}

// ---------------------------------------------------------------- 封面

@Composable
private fun PosterLayer(poster: String, resolving: Boolean, canPlay: Boolean, onPlay: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (poster.isNotBlank()) {
            coil3.compose.AsyncImage(
                model = com.github.tvbox.osc.mobile.ui.image.rememberPicModel(poster),
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.25f),
                            1f to Color.Black.copy(alpha = 0.45f),
                        ),
                    ),
            )
        }
        if (resolving) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.2.dp,
                modifier = Modifier.align(Alignment.Center).size(24.dp),
            )
        } else {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(58.dp)
                    .clip(CircleShape)
                    .background(CircleScrim)
                    .clickableNoRipple(enabled = canPlay, onClick = onPlay),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = "播放",
                    tint = if (canPlay) Color.White else Color.White.copy(alpha = 0.4f),
                    modifier = Modifier.size(34.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------- 内嵌

@Composable
private fun InlineChrome(
    session: PlayerSession,
    dragging: Float,
    onDrag: (Float) -> Unit,
    onSeekCommit: (Long) -> Unit,
    title: String,
    meta: String,
    onBack: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    hasPrev: Boolean,
    hasNext: Boolean,
    onToggleFullscreen: () -> Unit,
    onOpen: (PlayerSheet) -> Unit,
) {
    val shown = if (dragging >= 0f) dragging.toLong() else session.position

    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.46f),
                        1f to Color.Transparent,
                    ),
                )
                .padding(start = 8.dp, end = 10.dp, top = 2.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", 34.dp, onClick = onBack)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (session.videoSizeText.isBlank()) meta else "${session.videoSizeText}  $meta",
                    color = Color.White.copy(alpha = 0.64f),
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ActionPill {
                OverlayIcon(Icons.Rounded.ChatBubble, "弹幕", session.danmakuOn, 32.dp) { session.toggleDanmaku() }
                OverlayIcon(Icons.Rounded.Subtitles, "字幕", session.subtitleOn, 32.dp) { onOpen(PlayerSheet.Subtitle) }
            }
            Spacer(Modifier.width(6.dp))
            OverlayIcon(Icons.Rounded.MoreHoriz, "更多设置", false, 32.dp) { onOpen(PlayerSheet.Settings) }
        }

        Transport(session = session, hasPrev = hasPrev, hasNext = hasNext, onPrev = onPrev, onNext = onNext)

        if (session.bottomProgress != 2) Row(
            Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.5f),
                    ),
                )
                .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TimeLabel(formatTime(shown), compact = false)
            Spacer(Modifier.width(8.dp))
            ProSlider(
                position = shown,
                duration = session.duration,
                buffered = session.buffered,
                trackHeight = 2.2.dp,
                thumbRadius = 6.dp,
                onDrag = onDrag,
                onCommit = onSeekCommit,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            TimeLabel(formatTime(session.duration), compact = false)
            Spacer(Modifier.width(8.dp))
            OverlayIcon(Icons.Rounded.Fullscreen, "全屏", false, 32.dp, onToggleFullscreen)
        }
    }
}

// ---------------------------------------------------------------- 全屏

@Composable
private fun FullscreenChrome(
    session: PlayerSession,
    statusTop: Dp,
    navBottom: Dp,
    dragging: Float,
    onDrag: (Float) -> Unit,
    onSeekCommit: (Long) -> Unit,
    title: String,
    meta: String,
    episodeName: String,
    onBack: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    hasPrev: Boolean,
    hasNext: Boolean,
    onToggleFullscreen: () -> Unit,
    onToggleLock: () -> Unit,
    onOpen: (PlayerSheet) -> Unit,
) {
    val shown = if (dragging >= 0f) dragging.toLong() else session.position
    val clock = rememberClock()
    val battery = rememberBatteryLevel()

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.52f),
                        1f to Color.Transparent,
                    ),
                )
                .padding(start = 8.dp, end = 10.dp, top = statusTop + 2.dp, bottom = 12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = clock,
                    color = Color.White,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(start = 6.dp),
                )
                Text(
                    text = PlayerHelper.getDisplaySpeed(session.tcpSpeed, false),
                    color = Color.White.copy(alpha = 0.76f),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(start = 10.dp),
                )
                Spacer(Modifier.weight(1f))
                Icon(
                    Icons.Rounded.BatteryFull,
                    contentDescription = "电量",
                    tint = Color.White.copy(alpha = 0.82f),
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = "$battery%",
                    color = Color.White.copy(alpha = 0.82f),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(start = 4.dp, end = 6.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickableNoRipple(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "退出全屏",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.5).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (session.videoSizeText.isBlank()) episodeName else "${session.videoSizeText}  $episodeName",
                        color = Color.White.copy(alpha = 0.64f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                ActionPill {
                    OverlayIcon(Icons.Rounded.ChatBubble, "弹幕", session.danmakuOn, 36.dp) { session.toggleDanmaku() }
                    OverlayIcon(Icons.Rounded.GraphicEq, "音轨", false, 36.dp) { onOpen(PlayerSheet.Audio) }
                    OverlayIcon(Icons.Rounded.Subtitles, "字幕", session.subtitleOn, 36.dp) { onOpen(PlayerSheet.Subtitle) }
                    OverlayIcon(Icons.Rounded.Memory, "内核", false, 36.dp) { onOpen(PlayerSheet.Engine) }
                }
                Spacer(Modifier.width(8.dp))
                OverlayIcon(Icons.Rounded.PhotoCamera, "截图", false, 36.dp) { session.screenshot() }
                Spacer(Modifier.width(4.dp))
                OverlayIcon(Icons.Rounded.MoreHoriz, "更多设置", false, 36.dp) { onOpen(PlayerSheet.Settings) }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            Transport(session = session, hasPrev = hasPrev, hasNext = hasNext, onPrev = onPrev, onNext = onNext)
            Column(
                Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 10.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(listOf(Color(0x5A404A54), Color(0x3020272E))))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(24.dp))
                    .padding(5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                GlassIconButton(Icons.Rounded.LockOpen, "锁屏", 38.dp, onClick = onToggleLock)
                Box(Modifier.width(24.dp).height(1.dp).background(Color.White.copy(alpha = 0.08f)))
                GlassIconButton(Icons.Rounded.Search, "弹幕搜索", 38.dp) { onOpen(PlayerSheet.DanmakuSearch) }
            }
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 10.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(listOf(Color(0x5A404A54), Color(0x3020272E))))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(24.dp))
                    .padding(5.dp),
            ) {
                GlassIconButton(Icons.Rounded.ScreenRotation, "切换全屏方向", 38.dp, onClick = onToggleFullscreen)
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.62f),
                    ),
                )
                .padding(start = 10.dp, end = 10.dp, top = 18.dp, bottom = navBottom + 10.dp),
        ) {
            Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                TimeLabel(formatTime(shown), compact = true)
                Spacer(Modifier.width(10.dp))
                ProSlider(
                    position = shown,
                    duration = session.duration,
                    buffered = session.buffered,
                    trackHeight = 2.6.dp,
                    thumbRadius = 3.8.dp,
                    onDrag = onDrag,
                    onCommit = onSeekCommit,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                TimeLabel(formatTime(session.duration), compact = true)
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                DetailSnapshot(title = title, episode = episodeName, meta = meta)
                Spacer(Modifier.weight(1f))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DockAction(Icons.Rounded.FormatListBulleted, "选集") { onOpen(PlayerSheet.Episodes) }
                    DockAction(Icons.Rounded.Speed, "倍速 ${formatSpeedLabel(session.speed)}") { onOpen(PlayerSheet.Speed) }
                    DockAction(Icons.Rounded.AspectRatio, "画面 ${PlayerHelper.getScaleName(session.scale)}") {
                        onOpen(PlayerSheet.Scale)
                    }
                    DockAction(Icons.Rounded.Fullscreen, "退出全屏") { onToggleFullscreen() }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 部件

/** 右上角那组图标：装进一个玻璃胶囊 */
@Composable
private fun ActionPill(content: @Composable () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color.White.copy(alpha = 0.07f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(20.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
    }
}

@Composable
private fun OverlayIcon(
    icon: ImageVector,
    label: String,
    active: Boolean,
    size: Dp,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (active) Color(0x4A55B8FF) else Color.Transparent)
            .clickableNoRipple(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) Color(0xFFBFE2FF) else Color.White,
            modifier = Modifier.size(size * 0.55f),
        )
    }
}

@Composable
private fun GlassIconButton(
    icon: ImageVector,
    label: String,
    size: Dp = 36.dp,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(GlassFill)
            .border(1.dp, GlassLine, CircleShape)
            .clickableNoRipple(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = Color.White,
            modifier = Modifier.size(size * 0.5f),
        )
    }
}

/** 底部图标组，44 圆角 17 的胶囊 */
@Composable
private fun DockAction(
    icon: ImageVector,
    label: String,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(
                if (active) {
                    Brush.linearGradient(listOf(PillActiveStart, PillActiveEnd))
                } else {
                    Brush.linearGradient(listOf(CircleScrim, CircleScrim))
                },
            )
            .clickableNoRipple(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) Color.White else InkPrimary,
            modifier = Modifier.size(21.dp),
        )
    }
}

/** 中间：上一集 / 播放暂停 / 下一集 */
@Composable
private fun Transport(
    session: PlayerSession,
    hasPrev: Boolean,
    hasNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    Row(
        Modifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        FloatTransport(Icons.Rounded.SkipPrevious, "上一集", hasPrev, onPrev, 44.dp)
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .size(58.dp)
                .clip(CircleShape)
                .background(CircleScrim)
                .clickableNoRipple { session.togglePlay() },
            contentAlignment = Alignment.Center,
        ) {
            if (session.playState == VideoView.STATE_BUFFERING ||
                session.playState == VideoView.STATE_PREPARING
            ) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.2.dp,
                    modifier = Modifier.size(22.dp),
                )
            } else {
                Icon(
                    imageVector = if (session.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (session.playing) "暂停" else "播放",
                    tint = Color.White,
                    modifier = Modifier.size(if (session.playing) 30.dp else 34.dp),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        FloatTransport(Icons.Rounded.SkipNext, "下一集", hasNext, onNext, 44.dp)
    }
}

@Composable
private fun FloatTransport(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    size: Dp,
) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(CircleScrim)
            .clickableNoRipple(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = Color.White.copy(alpha = if (enabled) 0.94f else 0.3f),
            modifier = Modifier.size(size * 0.55f),
        )
    }
}

/** 底部左侧的影片卡：标题 + 备注/导演/演员 */
@Composable
private fun DetailSnapshot(title: String, episode: String, meta: String) {
    Row(
        Modifier
            .widthIn(max = 300.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.FormatListBulleted,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.size(15.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        Column {
            Text(
                text = if (episode.isBlank()) title else "$title - $episode",
                color = Color.White,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    color = Color.White.copy(alpha = 0.66f),
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DanmakuToast(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.92f),
        fontSize = 12.sp,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.12f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun TimeLabel(text: String, compact: Boolean) {
    Text(
        text = text,
        color = Color.White.copy(alpha = if (compact) 0.74f else 0.72f),
        fontSize = if (compact) 10.5.sp else 11.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
    )
}

@Composable
private fun UnlockPill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(19.dp))
            .background(Color.Black.copy(alpha = 0.34f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(19.dp))
            .clickableNoRipple(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Lock, contentDescription = "解锁", tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("解锁", color = Color.White, fontSize = 11.sp)
    }
}

// ---------------------------------------------------------------- 进度条

@Composable
private fun ProSlider(
    position: Long,
    duration: Long,
    buffered: Int,
    trackHeight: Dp,
    thumbRadius: Dp,
    onDrag: (Float) -> Unit,
    onCommit: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val total = duration.coerceAtLeast(1L)
    var localFraction by remember { mutableFloatStateOf(-1f) }
    val fraction = if (localFraction >= 0f) localFraction else (position.toFloat() / total).coerceIn(0f, 1f)
    val height = thumbRadius * 2 + 12.dp

    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .pointerInput(total) {
                detectTapGestures { offset ->
                    val f = (offset.x / size.width).coerceIn(0f, 1f)
                    onCommit((total * f).toLong())
                }
            }
            .pointerInput(total) {
                detectDragGestures(
                    onDragStart = { offset ->
                        localFraction = (offset.x / size.width).coerceIn(0f, 1f)
                        onDrag(total * localFraction)
                    },
                    onDragEnd = {
                        if (localFraction >= 0f) onCommit((total * localFraction).toLong())
                        localFraction = -1f
                    },
                    onDragCancel = { localFraction = -1f },
                    onDrag = { change, _ ->
                        val f = (change.position.x / size.width).coerceIn(0f, 1f)
                        localFraction = f
                        onDrag(total * f)
                    },
                )
            },
    ) {
        val centerY = size.height / 2f
        val track = trackHeight.toPx()
        val radius = thumbRadius.toPx()

        drawLine(
            color = Color.White.copy(alpha = 0.12f),
            start = Offset(0f, centerY),
            end = Offset(size.width, centerY),
            strokeWidth = track,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = Color.White.copy(alpha = 0.28f),
            start = Offset(0f, centerY),
            end = Offset(size.width * (buffered / 100f), centerY),
            strokeWidth = track,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = Color.White,
            start = Offset(0f, centerY),
            end = Offset(size.width * fraction, centerY),
            strokeWidth = track,
            cap = StrokeCap.Round,
        )
        drawCircle(
            color = Color.White,
            radius = radius,
            center = Offset((size.width * fraction).coerceIn(radius, size.width - radius), centerY),
        )
    }
}

// ---------------------------------------------------------------- 手势

@Composable
private fun GestureLayer(
    session: PlayerSession,
    enabled: Boolean,
    fullscreen: Boolean,
    onToggleControls: () -> Unit,
    onHud: (GestureHud) -> Unit,
    onSeekPreview: (Long) -> Unit,
    onSeekCommit: (Long) -> Unit,
    onToggleFullscreen: () -> Unit,
) {
    val context = LocalContext.current
    val audio = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    val activity = remember(context) { context.findActivity() }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onTap = { onToggleControls() },
                    onDoubleTap = { session.togglePlay() },
                )
            }
            .pointerInput(enabled, fullscreen) {
                if (!enabled) return@pointerInput
                var mode = 0 // 1 进度 2 亮度 3 音量 4 全屏
                var start = Offset.Zero
                var startPosition = 0L
                var level = 0f
                detectDragGestures(
                    onDragStart = { offset ->
                        mode = 0
                        start = offset
                        startPosition = session.position
                        level = 0f
                    },
                    onDragEnd = {
                        if (mode == 1) onSeekCommit((startPosition + (level * session.duration)).toLong())
                        level = 0f
                        mode = 0
                    },
                    onDragCancel = {
                        level = 0f
                        mode = 0
                    },
                    onDrag = { change, drag ->
                        change.consume()
                        if (start.x < 40f || start.x > size.width - 40f) return@detectDragGestures
                        if (mode == 0) {
                            val dx = change.position.x - start.x
                            val dy = change.position.y - start.y
                            mode = when {
                                abs(dx) > abs(dy) * 3 && abs(dx) > 12f -> 1
                                abs(dy) > abs(dx) * 3 && abs(dy) > 12f ->
                                    when {
                                        change.position.x < size.width / 3f -> 2
                                        change.position.x > size.width * 2 / 3f -> 3
                                        else -> 4
                                    }
                                else -> 0
                            }
                        }
                        when (mode) {
                            1 -> {
                                val total = session.duration.coerceAtLeast(1L)
                                level += drag.x / size.width
                                level = level.coerceIn(
                                    -startPosition.toFloat() / total,
                                    1f - startPosition.toFloat() / total,
                                )
                                val target = (startPosition + level * total).toLong()
                                onSeekPreview(target)
                                onHud(
                                    GestureHud(
                                        Icons.Rounded.PlayArrow,
                                        "${formatTime(startPosition)} → ${formatTime(target)}",
                                        (startPosition + level * total) / total,
                                    ),
                                )
                            }

                            2 -> {
                                level = (level - drag.y / size.height).coerceIn(0f, 1f)
                                applyBrightness(activity, level)
                                onHud(GestureHud(Icons.Rounded.BrightnessHigh, "亮度 ${(level * 100).roundToInt()}%", level))
                            }

                            3 -> {
                                level = (level - drag.y / size.height).coerceIn(0f, 1f)
                                applyVolume(audio, level)
                                onHud(GestureHud(Icons.Rounded.VolumeUp, "音量 ${(level * 100).roundToInt()}%", level))
                            }

                            4 -> {
                                val dy = change.position.y - start.y
                                if (abs(dy) > size.height * 0.08f) {
                                    onToggleFullscreen()
                                    mode = 0
                                }
                            }
                        }
                    },
                )
            },
    )
}

private fun applyBrightness(activity: Activity?, value: Float) {
    val window = activity?.window ?: return
    val params = window.attributes
    params.screenBrightness = value.coerceIn(0.02f, 1f)
    window.attributes = params
}

private fun applyVolume(audio: AudioManager?, value: Float) {
    audio ?: return
    val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    val target = (value * max).roundToInt().coerceIn(0, max)
    audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
}

@Composable
private fun GestureHudView(hud: GestureHud) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(bottom = 40.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black.copy(alpha = 0.55f))
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(hud.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(hud.label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(10.dp))
            Canvas(Modifier.width(72.dp).height(4.dp)) {
                drawLine(
                    Color.White.copy(alpha = 0.24f),
                    Offset(0f, size.height / 2f),
                    Offset(size.width, size.height / 2f),
                    strokeWidth = size.height,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    Color.White,
                    Offset(0f, size.height / 2f),
                    Offset(size.width * hud.progress.coerceIn(0f, 1f), size.height / 2f),
                    strokeWidth = size.height,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

// ---------------------------------------------------------------- 屏显

@Composable
private fun OsdCorners(session: PlayerSession, fullscreen: Boolean, statusTop: Dp) {
    val clock = rememberClock()
    val size = session.osdFontSize.sp
    val shadow = androidx.compose.ui.graphics.Shadow(
        color = Color.Black.copy(alpha = 0.75f),
        offset = androidx.compose.ui.geometry.Offset(0f, 2f),
        blurRadius = 10f,
    )
    val pad = if (fullscreen) 16.dp else 12.dp
    Box(Modifier.fillMaxSize()) {
        if (session.osdTitle) {
            Column(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(start = pad, top = statusTop + pad),
            ) {
                Text(
                    text = session.title,
                    color = Color.White,
                    fontSize = (session.osdFontSize + 2).sp,
                    fontWeight = FontWeight.SemiBold,
                    style = androidx.compose.ui.text.TextStyle(shadow = shadow),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (session.videoSizeText.isNotBlank()) {
                    Text(
                        text = session.videoSizeText,
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = size,
                        style = androidx.compose.ui.text.TextStyle(shadow = shadow),
                    )
                }
            }
        }
        if (session.osdTime) {
            Text(
                text = clock,
                color = Color.White,
                fontSize = size,
                fontWeight = FontWeight.Medium,
                style = androidx.compose.ui.text.TextStyle(shadow = shadow),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = pad, top = statusTop + pad),
            )
        }
        if (session.osdProgress) {
            Text(
                text = "${formatTime(session.position)}/${formatTime(session.duration)}",
                color = Color.White,
                fontSize = size,
                fontWeight = FontWeight.Medium,
                style = androidx.compose.ui.text.TextStyle(shadow = shadow),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = pad, bottom = pad),
            )
        }
        if (session.osdSpeed) {
            Text(
                text = PlayerHelper.getDisplaySpeed(session.tcpSpeed, false),
                color = Color.White,
                fontSize = size,
                fontWeight = FontWeight.Medium,
                style = androidx.compose.ui.text.TextStyle(shadow = shadow),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = pad, bottom = pad),
            )
        }
    }
}// ---------------------------------------------------------------- 工具

@Composable
private fun rememberClock(): String {
    var text by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val format = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (true) {
            text = format.format(Date())
            delay(1000)
        }
    }
    return text
}

@Composable
private fun rememberBatteryLevel(): Int {
    val context = LocalContext.current
    var level by remember { mutableIntStateOf(-1) }
    LaunchedEffect(Unit) {
        while (true) {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val raw = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            if (raw >= 0 && scale > 0) level = raw * 100 / scale
            delay(20_000)
        }
    }
    return if (level < 0) 0 else level
}

internal fun formatTime(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val total = (ms / 1000).toInt()
    val hour = total / 3600
    val minute = (total % 3600) / 60
    val second = total % 60
    return if (hour > 0) "%d:%02d:%02d".format(hour, minute, second) else "%02d:%02d".format(minute, second)
}

internal fun formatSpeedLabel(value: Float): String =
    if (value == 1f) "正常" else if (value == value.toInt().toFloat()) "${value.toInt()}.0x" else "${value}x"

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

private fun Modifier.clickableNoRipple(enabled: Boolean = true, onClick: () -> Unit): Modifier =
    this.clickable(
        enabled = enabled,
        indication = null,
        interactionSource = MutableInteractionSource(),
        onClick = onClick,
    )
