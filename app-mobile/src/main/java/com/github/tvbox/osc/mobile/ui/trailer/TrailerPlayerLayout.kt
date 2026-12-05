package com.github.tvbox.osc.mobile.ui.trailer

import android.content.Context
import android.media.AudioManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import com.github.tvbox.osc.mobile.ui.tmdb.PortraitSheetArtwork
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbFrostedBackdrop
import com.github.tvbox.osc.mobile.ui.tmdb.tmdbGlassColors
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.tmdb.ImdbTrailer
import com.github.tvbox.osc.mobile.ui.player.PlayerSession
import com.github.tvbox.osc.mobile.ui.player.formatTime
import kotlinx.coroutines.delay
import xyz.doikki.videoplayer.player.VideoView
import kotlin.math.roundToInt

@Composable
internal fun TrailerPlayerLayout(
    session: PlayerSession, trailers: List<ImdbTrailer>, selected: ImdbTrailer, title: String, artwork: PortraitSheetArtwork,
    fullscreen: Boolean, panel: TrailerPanel?, playback: TrailerPlaybackState,
    onSelect: (ImdbTrailer) -> Unit, onPanel: (TrailerPanel?) -> Unit, onFullscreen: () -> Unit,
    onDismiss: () -> Unit, onRetry: () -> Unit, onMute: () -> Unit,
) {
    val index = trailers.indexOfFirst { it.videoId == selected.videoId }
    val cover = selected.thumbnailUrl ?: artwork.url
    val error = playback.error
    var visible by remember(fullscreen, selected.videoId) { mutableStateOf(true) }
    var scrubbing by remember(session, fullscreen) { mutableStateOf(false) }
    LaunchedEffect(fullscreen, visible, session.playing, panel, scrubbing) {
        if (fullscreen && visible && session.playing && panel == null && !scrubbing) {
            delay(3_500)
            visible = false
        }
    }
    val chrome = !fullscreen || visible || !session.playing || panel != null || scrubbing
    val completed = session.playState == VideoView.STATE_PLAYBACK_COMPLETED
    val canToggle = completed || session.playState in setOf(VideoView.STATE_PLAYING, VideoView.STATE_PAUSED, VideoView.STATE_BUFFERED)
    val toggle = { if (completed) onRetry() else session.togglePlay() }
    MaterialTheme(colorScheme = tmdbGlassColors(artwork.tint)) {
        Box(Modifier.fillMaxSize()) {
            if (!fullscreen) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .18f), Color.Black.copy(alpha = .62f))))
                    .clickable(onClickLabel = "关闭预览", onClick = onDismiss))
            }
            val safe = if (fullscreen) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 12.dp, vertical = 10.dp)
            BoxWithConstraints(Modifier.fillMaxSize().then(safe), contentAlignment = Alignment.BottomCenter) {
                val wide = maxWidth > maxHeight
                val compact = !fullscreen && maxHeight < 460.dp
                val previewWidth = minOf(maxWidth, 580.dp, ((maxHeight - if (compact) 154.dp else 200.dp).coerceAtLeast(80.dp)) * 16f / 9f + 24.dp)
                val shape = RoundedCornerShape(26.dp)
                val card = if (fullscreen) Modifier.fillMaxSize() else Modifier.align(if (wide) Alignment.BottomEnd else Alignment.BottomCenter)
                    .width(previewWidth).shadow(16.dp, shape).clip(shape)
                Box(card) {
                    if (!fullscreen) TmdbFrostedBackdrop(artwork, shape)
                    val padding = if (fullscreen) Modifier else Modifier.padding(horizontal = 12.dp, vertical = if (compact) 6.dp else 12.dp)
                    Column(Modifier.fillMaxWidth().then(padding)) {
                        if (!fullscreen) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).padding(start = 4.dp, end = 4.dp)) {
                                    Text(title.ifBlank { selected.title }, fontWeight = FontWeight.SemiBold, fontSize = 17.sp,
                                        color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (title.isNotBlank() && title != selected.title && !compact) Text(selected.title,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                TrailerIcon(if (session.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                    if (session.muted) "取消静音" else "静音", onMute)
                                TrailerIcon(Icons.Rounded.Fullscreen, "进入全屏", onFullscreen)
                                TrailerIcon(Icons.Rounded.Close, "关闭预告片", onDismiss)
                            }
                            Spacer(Modifier.height(if (compact) 2.dp else 8.dp))
                        }
                        val viewport = if (fullscreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp))
                        Box(viewport.background(Color.Black), contentAlignment = Alignment.Center) {
                            key(session) { AndroidView(factory = { session.host }, modifier = Modifier.fillMaxSize()) }
                            if (session.playState == VideoView.STATE_IDLE || session.playState == VideoView.STATE_PREPARING || error != null) {
                                AsyncImage(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .5f)))
                            }
                            Box(Modifier.fillMaxSize().clickable(enabled = fullscreen || canToggle,
                                onClickLabel = if (fullscreen) "显示或隐藏播放控件" else if (session.playing) "暂停视频" else "播放视频") {
                                if (fullscreen) visible = !visible else toggle()
                            })
                            if (fullscreen && chrome) {
                                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .56f), Color.Transparent, Color.Black.copy(alpha = .55f)))))
                                Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.SpaceBetween) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        TrailerIcon(Icons.AutoMirrored.Rounded.ArrowBack, "退出全屏", onFullscreen)
                                        Text(selected.title, Modifier.weight(1f).padding(horizontal = 6.dp), fontWeight = FontWeight.Medium,
                                            color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        TrailerOptionAnchor(TrailerPanel.Quality, panel, artwork, trailers, index, playback, onPanel, onSelect) {
                                            TrailerAction(playback.sources.getOrNull(playback.index)?.label ?: "画质", Icons.Rounded.Tune, "切换画质",
                                                enabled = playback.sources.isNotEmpty()) { onPanel(TrailerPanel.Quality) }
                                        }
                                        TrailerOptionAnchor(TrailerPanel.Episodes, panel, artwork, trailers, index, playback, onPanel, onSelect) {
                                            TrailerAction("选集", Icons.Rounded.VideoLibrary, "选集") { onPanel(TrailerPanel.Episodes) }
                                        }
                                        TrailerOptionAnchor(TrailerPanel.Volume, panel, artwork, trailers, index, playback, onPanel, onSelect) {
                                            TrailerIcon(if (session.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                                "调节音量", { onPanel(TrailerPanel.Volume) })
                                        }
                                    }
                                    TrailerTimeline(session, selected.durationSeconds, error == null, { scrubbing = it },
                                        Modifier.align(Alignment.CenterHorizontally).widthIn(max = 880.dp))
                                }
                                if (error == null) Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TrailerIcon(Icons.Rounded.SkipPrevious, "上一条", { onSelect(trailers[index - 1]) }, enabled = index > 0)
                                    TrailerIcon(if (session.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        if (session.playing) "暂停" else "播放", toggle, large = true, enabled = canToggle)
                                    TrailerIcon(Icons.Rounded.SkipNext, "下一条", { onSelect(trailers[index + 1]) }, enabled = index in 0 until trailers.lastIndex)
                                }
                            } else if (!fullscreen && !session.playing && canToggle && error == null) {
                                TrailerIcon(Icons.Rounded.PlayArrow, if (completed) "重播" else "继续播放", toggle, large = true)
                            }
                            if (error != null) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(error, color = Color.White, fontSize = 14.sp)
                                    TextButton(onClick = onRetry) { Text("重试") }
                                }
                            } else if (!canToggle && (!fullscreen || !chrome)) {
                                CircularProgressIndicator(Modifier.size(28.dp), color = MaterialTheme.colorScheme.primary, strokeWidth = 2.dp)
                            }
                        }
                        if (!fullscreen) {
                            TrailerTimeline(session, selected.durationSeconds, error == null, {}, Modifier.padding(horizontal = 4.dp))
                            Row(Modifier.fillMaxWidth().padding(horizontal = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("预告片", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text("${index + 1}/${trailers.size}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                            }
                            Spacer(Modifier.height(6.dp))
                            TrailerStrip(trailers, index, artwork.url, onSelect, compact)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrailerIcon(icon: ImageVector, label: String, onClick: () -> Unit, large: Boolean = false, enabled: Boolean = true) {
    val scheme = MaterialTheme.colorScheme
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(if (large) 64.dp else 48.dp)) {
        Box(Modifier.size(if (large) 60.dp else 36.dp).background(Brush.verticalGradient(listOf(
            scheme.primaryContainer.copy(alpha = if (enabled) .82f else .24f), Color(0xD415191F))), CircleShape)
            .border(.75.dp, scheme.outlineVariant, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(if (large) 32.dp else 20.dp), tint = Color.White.copy(alpha = if (enabled) 1f else .35f))
        }
    }
}

@Composable
private fun TrailerAction(text: String, icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.height(48.dp).padding(horizontal = 3.dp), contentAlignment = Alignment.Center) {
        Row(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = .75f))
            .border(.75.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .height(36.dp).padding(horizontal = 12.dp).semantics { contentDescription = label },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(icon, null, Modifier.size(15.dp), tint = Color.White)
            Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun TrailerStrip(trailers: List<ImdbTrailer>, selectedIndex: Int, artwork: String, onSelect: (ImdbTrailer) -> Unit, compact: Boolean) {
    val state = rememberLazyListState()
    LaunchedEffect(selectedIndex) {
        if (selectedIndex >= 0 && state.layoutInfo.visibleItemsInfo.none { it.index == selectedIndex }) state.scrollToItem(selectedIndex)
    }
    LazyRow(Modifier.fillMaxWidth(), state = state, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        itemsIndexed(trailers, key = { _, t -> t.videoId }) { index, trailer ->
            val shape = RoundedCornerShape(8.dp)
            Box(Modifier.width(if (compact) 82.dp else 110.dp).aspectRatio(16f / 9f).clip(shape).background(Color.DarkGray)
                .border(if (index == selectedIndex) 2.dp else 1.dp, Color.White.copy(alpha = if (index == selectedIndex) .92f else .22f), shape)
                .semantics { selected = index == selectedIndex }.clickable(role = Role.Button) { onSelect(trailer) }) {
                AsyncImage(trailer.thumbnailUrl ?: artwork, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .75f)))))
                Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(trailer.title, Modifier.weight(1f), color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    trailer.durationSeconds?.let { Text(formatTime(it * 1000L), Modifier.padding(start = 3.dp), color = Color.White, fontSize = 10.sp) }
                }
            }
        }
    }
}

@Composable
private fun TrailerOptionAnchor(
    kind: TrailerPanel, opened: TrailerPanel?, artwork: PortraitSheetArtwork, trailers: List<ImdbTrailer>,
    index: Int, playback: TrailerPlaybackState, onPanel: (TrailerPanel?) -> Unit, onSelect: (ImdbTrailer) -> Unit,
    button: @Composable () -> Unit,
) {
    Box {
        button()
        if (kind == opened) {
            val margin = with(LocalDensity.current) { 10.dp.roundToPx() }
            val position = remember(margin) {
                object : PopupPositionProvider {
                    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                        val end = if (layoutDirection == LayoutDirection.Ltr) anchorBounds.right - popupContentSize.width else anchorBounds.left
                        val x = end.coerceIn(margin, (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin))
                        val below = anchorBounds.bottom + margin
                        val lastTop = (windowSize.height - popupContentSize.height - margin).coerceAtLeast(margin)
                        return IntOffset(x, below.coerceIn(margin, lastTop))
                    }
                }
            }
            Popup(popupPositionProvider = position, onDismissRequest = { onPanel(null) }, properties = PopupProperties(focusable = true)) {
                val shape = RoundedCornerShape(20.dp)
                val config = LocalConfiguration.current
                val width = when (kind) { TrailerPanel.Quality -> 174.dp; TrailerPanel.Episodes -> 290.dp; TrailerPanel.Volume -> 228.dp }
                val heading = when (kind) { TrailerPanel.Quality -> "画质"; TrailerPanel.Episodes -> "选集"; TrailerPanel.Volume -> "音量" }
                Box(Modifier.width(minOf(width, (config.screenWidthDp.dp - 24.dp).coerceAtLeast(1.dp)))
                    .shadow(12.dp, shape).clip(shape)) {
                    TmdbFrostedBackdrop(artwork, shape)
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(heading, Modifier.padding(start = 6.dp, bottom = 6.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        if (kind == TrailerPanel.Volume) {
                            TrailerVolume()
                        } else {
                            val quality = kind == TrailerPanel.Quality
                            val current = if (quality) playback.index else index
                            val count = if (quality) playback.sources.size else trailers.size
                            val state = rememberLazyListState(initialFirstVisibleItemIndex = current.coerceAtLeast(0))
                            LazyColumn(Modifier.fillMaxWidth().heightIn(max = minOf(240.dp, (config.screenHeightDp.dp - 142.dp).coerceAtLeast(52.dp))), state = state) {
                                items(count) { i ->
                                    val label = if (quality) {
                                        val source = playback.sources[i]
                                        source.label ?: if (source.cacheOnly) "离线片源 ${i + 1}" else "片源 ${i + 1}"
                                    } else "${i + 1}. ${trailers[i].title}"
                                    val active = i == current
                                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                        .background(if (active) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
                                        .clickable(role = Role.Button) {
                                            if (quality) playback.selectQuality(i) else onSelect(trailers[i])
                                            onPanel(null)
                                        }.heightIn(min = 44.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(label, Modifier.weight(1f), color = Color.White, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        if (active) Icon(Icons.Rounded.Check, "已选中", Modifier.size(17.dp), tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrailerVolume() {
    val context = LocalContext.current
    val audio = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val stream = AudioManager.STREAM_MUSIC
    val maximum = audio.getStreamMaxVolume(stream).coerceAtLeast(1)
    var level by remember(audio) { mutableIntStateOf(audio.getStreamVolume(stream)) }
    LaunchedEffect(audio) {
        while (true) {
            level = audio.getStreamVolume(stream)
            delay(300)
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (level == 0) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, null)
        Slider(value = level.toFloat(), onValueChange = {
            val next = it.roundToInt().coerceIn(0, maximum)
            if (next != level) {
                audio.setStreamVolume(stream, next, 0)
                level = audio.getStreamVolume(stream)
            }
        }, modifier = Modifier.weight(1f).padding(horizontal = 12.dp).semantics { contentDescription = "媒体音量" },
            enabled = !audio.isVolumeFixed, valueRange = 0f..maximum.toFloat())
        Text("${(level * 100f / maximum).roundToInt()}%", fontSize = 13.sp)
    }
}
