package com.github.tvbox.osc.mobile.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.util.DanmuHelper
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.bean.DanmuSearchResult
import com.github.tvbox.osc.mobile.data.Episode
import com.github.tvbox.osc.player.TrackInfoBean
import com.github.tvbox.osc.util.PlayerHelper
import xyz.doikki.videoplayer.player.VideoView

enum class PlayerSheet {
    None,
    Speed,
    Audio,
    VideoTrack,
    Subtitle,
    DanmakuSearch,
    DanmakuSettings,
    Scale,
    Engine,
    Episodes,
    Settings,
}

private val SpeedOptions = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)

private val ScaleOptions = listOf(
    VideoView.SCREEN_SCALE_DEFAULT,
    VideoView.SCREEN_SCALE_16_9,
    VideoView.SCREEN_SCALE_4_3,
    VideoView.SCREEN_SCALE_MATCH_PARENT,
    VideoView.SCREEN_SCALE_ORIGINAL,
    VideoView.SCREEN_SCALE_CENTER_CROP,
)

@Composable
internal fun PlayerSheets(
    sheet: PlayerSheet,
    session: PlayerSession,
    fullscreen: Boolean,
    episodes: List<Pair<Int, Episode>>,
    episodeIndex: Int,
    onSelectEpisode: (Int) -> Unit,
    onToggleFullscreen: () -> Unit,
    onToggleLock: () -> Unit,
    onToggleOrientation: () -> Unit,
    onOpenSheet: (PlayerSheet) -> Unit,
    onDismiss: () -> Unit,
) {
    when (sheet) {
        PlayerSheet.None -> Unit

        PlayerSheet.Speed -> Popover(Alignment.BottomEnd, (-92).dp, onDismiss) {
            SpeedOptions.forEach { value ->
                PopoverRow(formatSpeedLabel(value), selected = value == session.speed) {
                    session.updateSpeed(value)
                    onDismiss()
                }
            }
        }

        PlayerSheet.Audio -> TrackPopover(
            tracks = session.tracks(TrackKind.Audio),
            empty = "只有一条音轨",
            onPick = { session.selectTrack(TrackKind.Audio, it); onDismiss() },
            onDismiss = onDismiss,
        )

        PlayerSheet.VideoTrack -> TrackPopover(
            tracks = session.tracks(TrackKind.Video),
            empty = "只有一条视轨",
            onPick = { session.selectTrack(TrackKind.Video, it); onDismiss() },
            onDismiss = onDismiss,
        )

        PlayerSheet.Subtitle -> PlayerPanel(
            title = "字幕",
            subtitle = if (session.subtitleOn) "已开启" else "已关闭",
            onDismiss = onDismiss,
        ) {
            PanelRow(title = "关闭字幕", selected = !session.subtitleOn) {
                session.showSubtitle(false)
                onDismiss()
            }
            PanelDivider()
            val tracks = session.tracks(TrackKind.Subtitle)
            if (tracks.isEmpty()) {
                Text(
                    text = "这个视频没有内挂字幕",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                )
            } else {
                tracks.forEachIndexed { index, track ->
                    PanelRow(title = track.label(), selected = track.selected && session.subtitleOn) {
                        session.showSubtitle(true)
                        session.selectTrack(TrackKind.Subtitle, track)
                        onDismiss()
                    }
                    if (index != tracks.lastIndex) PanelDivider()
                }
            }
            PanelSection("字号")
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(18 to "小", 24 to "中", 30 to "大").forEach { (size, label) ->
                    PanelChip(label, selected = false) { session.setSubtitleTextSize(size) }
                }
            }
            PanelSection("位置")
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(0 to "低", 1 to "中", 2 to "高").forEach { (level, label) ->
                    PanelChip(label, session.subtitlePosition == level) { session.applySubtitlePosition(level) }
                }
            }
            PanelSection("样式")
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(0 to "白", 1 to "黄", 2 to "粉").forEach { (style, label) ->
                    PanelChip(label, session.subtitleColor == style) { session.applySubtitleColor(style) }
                }
                PanelChip("描边", session.subtitleStroke) { session.toggleSubtitleStroke() }
            }
            PanelSection("时间轴")
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(-1000 to "-1s", -500 to "-0.5s", 500 to "+0.5s", 1000 to "+1s")
                    .forEach { (ms, label) -> PanelChip(label, selected = false) { session.shiftSubtitle(ms.toLong()) } }
            }
        }

        PlayerSheet.DanmakuSearch -> PlayerPanel(
            title = "弹幕搜索",
            subtitle = if (session.danmakuOn) "已开启" else "弹幕未开启",
            onDismiss = onDismiss,
        ) {
            DanmakuSearchPanel(session = session, onDismiss = onDismiss)
        }

        PlayerSheet.DanmakuSettings -> PlayerPanel(
            title = "弹幕设置",
            subtitle = "显示与样式",
            onDismiss = onDismiss,
        ) {
            DanmakuSettingsPanel(session = session)
        }
        PlayerSheet.Scale -> Popover(Alignment.BottomEnd, (-92).dp, onDismiss) {
            ScaleOptions.forEach { value ->
                PopoverRow(PlayerHelper.getScaleName(value), selected = value == session.scale) {
                    session.updateScale(value)
                    onDismiss()
                }
            }
        }

        PlayerSheet.Engine -> Popover(Alignment.TopEnd, 60.dp, onDismiss) {
            val engines = PlayerHelper.getPlayersInfo().filterKeys { it == 1 || it == 2 }.toList()
            engines.forEach { (type, name) ->
                PopoverRow(name, selected = session.engine == type) {
                    session.updateEngine(type)
                    onDismiss()
                }
            }
        }

        PlayerSheet.Episodes -> PlayerPanel(
            title = "选集",
            subtitle = "共 ${episodes.size} 集",
            onDismiss = onDismiss,
        ) {
            EpisodeGrid(episodes = episodes, current = episodeIndex) {
                onSelectEpisode(it)
                onDismiss()
            }
        }

        PlayerSheet.Settings -> PlayerSettingsPanel(
            session = session,
            fullscreen = fullscreen,
            onOpen = onOpenSheet,
            onToggleFullscreen = onToggleFullscreen,
            onToggleLock = onToggleLock,
            onToggleOrientation = onToggleOrientation,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun TrackPopover(
    tracks: List<TrackInfoBean>,
    empty: String,
    onPick: (TrackInfoBean) -> Unit,
    onDismiss: () -> Unit,
) {
    Popover(Alignment.BottomEnd, (-92).dp, onDismiss) {
        if (tracks.isEmpty()) {
            Text(
                text = empty,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            )
        } else {
            tracks.forEach { track ->
                PopoverRow(
                    title = track.label(),
                    detail = track.language.takeIf { it.isNotBlank() },
                    selected = track.selected,
                ) { onPick(track) }
            }
        }
    }
}

@Composable
private fun DanmakuSearchPanel(session: PlayerSession, onDismiss: () -> Unit) {
    var keyword by remember { mutableStateOf(session.title.substringBefore(" · ").trim()) }
    var episode by remember { mutableStateOf(session.episodeTitle.trim()) }
    var results by remember { mutableStateOf<List<DanmuSearchResult>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scheme = MaterialTheme.colorScheme

    Text(
        text = "接口：${session.danmakuApiLabel()}",
        fontSize = 11.sp,
        color = scheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 6.dp),
    )
    OutlinedTextField(
        value = keyword,
        onValueChange = { keyword = it },
        singleLine = true,
        label = { Text("片名", fontSize = 12.sp) },
        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
    )
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = episode,
        onValueChange = { episode = it },
        singleLine = true,
        label = { Text("集数（可空）", fontSize = 12.sp) },
        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
    )
    Spacer(Modifier.height(10.dp))
    PanelRow(
        title = if (searching) "搜索中…" else "搜索",
        detail = if (results.isNotEmpty()) "${results.size} 条" else null,
    ) {
        searching = true
        searched = true
        error = ""
        session.searchDanmaku(keyword, episode) { list, err ->
            results = list
            error = err
            searching = false
        }
    }
    if (searching) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(
                color = scheme.primary,
                strokeWidth = 2.dp,
                modifier = Modifier.width(14.dp).height(14.dp),
            )
        }
    }
    if (error.isNotBlank()) {
        Text(
            text = "失败：$error",
            fontSize = 12.sp,
            color = scheme.error,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        )
    }
    if (results.isEmpty() && searched && !searching && error.isBlank()) {
        Text(
            text = "这个片名在内置库里没有，换个名字或补上集数再试",
            fontSize = 12.sp,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
        )
    }
    results.forEach { item ->
        PanelDivider()
        PanelRow(title = item.name, detail = if (item.isBuiltIn) "内置" else null) {
            session.useDanmaku(item)
            onDismiss()
        }
    }
}
@Composable
private fun DanmakuSettingsPanel(session: PlayerSession) {
    PanelRow("弹幕开关", detail = if (session.danmakuOn) "开" else "关", selected = session.danmakuOn) {
        session.toggleDanmaku()
    }
    PanelDivider()
    PanelSection("显示")
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PanelChip("行数 ${session.danmakuLines}", selected = false) { session.cycleDanmakuLines() }
        PanelChip("字号 ${(session.danmakuScale * 100).toInt()}%", selected = false) { session.cycleDanmakuScale() }
        PanelChip("速度 ${session.danmakuSpeed}", selected = false) { session.cycleDanmakuSpeed() }
        PanelChip("透明 ${(session.danmakuAlpha * 100).toInt()}%", selected = false) { session.cycleDanmakuAlpha() }
    }
    PanelSection("样式")
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PanelChip("描边 ${session.danmakuStroke}", selected = false) { session.cycleDanmakuStroke() }
        PanelChip("间距 ${session.danmakuMargin}", selected = false) { session.cycleDanmakuMargin() }
        PanelChip("随机色", DanmuHelper.useRandomColor()) {
            DanmuHelper.setRandomColor(!DanmuHelper.useRandomColor())
            session.refreshDanmakuSettings()
        }
    }
    Text(
        text = "改动立即生效；引擎是 master.flame，行高/字重/静态时长这类原生参数暂不支持",
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 8.dp, top = 8.dp),
    )
}
@Composable
private fun EpisodeGrid(episodes: List<Pair<Int, Episode>>, current: Int, onPick: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val rows = ((episodes.size + 3) / 4).coerceIn(1, 6)
    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        modifier = Modifier.height((rows * 48).dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(episodes, key = { it.first }) { (index, episode) ->
            val selected = index == current
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (selected) scheme.primary.copy(alpha = 0.12f)
                        else scheme.surfaceVariant.copy(alpha = 0.4f),
                    )
                    .border(
                        1.dp,
                        if (selected) scheme.primary.copy(alpha = 0.5f) else Color.Transparent,
                        RoundedCornerShape(8.dp),
                    )
                    .clickable { onPick(index) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = episode.name,
                    fontSize = 12.sp,
                    color = if (selected) scheme.primary else scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

internal fun TrackInfoBean.label(): String = name.ifBlank { "轨道 $trackId" }