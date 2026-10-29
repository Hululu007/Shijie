package com.github.tvbox.osc.mobile.ui.shortdrama

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.mobile.data.shortdrama.DramaItem
import com.github.tvbox.osc.mobile.data.shortdrama.DramaProgress
import com.github.tvbox.osc.mobile.data.shortdrama.ShortDramaRepository
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

@Composable
internal fun DramaHistory(bottomInset: Dp, onItem: (DramaItem, Boolean) -> Unit) {
    val revision by ShortDramaRepository.revision.collectAsStateWithLifecycle()
    val browse = remember(revision) { ShortDramaRepository.browseHistory() }
    val watched = remember(revision) { ShortDramaRepository.history() }
    val favorites = remember(revision) { ShortDramaRepository.favorites() }
    val pages = listOf(browse, watched, favorites)
    val pager = rememberPagerState(pageCount = { 3 })
    val scope = rememberCoroutineScope()
    var clear by remember { mutableIntStateOf(-1) }
    val labels = listOf("浏览", "观看", "收藏")
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).height(38.dp)
            .clip(RoundedCornerShape(10.dp)).background(dramaInputColor()).padding(3.dp)) {
            labels.forEachIndexed { index, label ->
                val selected = pager.currentPage == index
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp))
                    .background(if (selected) MaterialTheme.colorScheme.surface else Color.Transparent)
                    .clickable { scope.launch { pager.animateScrollToPage(index) } }, contentAlignment = Alignment.Center) {
                    Text(label + pages[index].size.takeIf { it > 0 }?.let { " $it" }.orEmpty(), fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) DramaAccent else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
            val rows = pages[page]
            if (rows.isEmpty()) {
                DramaHistoryEmpty(page)
            } else {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${rows.size} ${if (page == 2) "部收藏" else "条记录"}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        Row(Modifier.clickable { clear = page }.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.DeleteSweep, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(3.dp)); Text("清空", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    val grouped = remember(rows) { if (page == 2) linkedMapOf("" to rows) else rows.groupBy { dramaDateGroup(it.updatedAt) } }
                    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomInset + 16.dp)) {
                        grouped.forEach { (label, group) ->
                            if (label.isNotEmpty()) item(key = "date_$label") {
                                Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.width(3.dp).height(12.dp).clip(RoundedCornerShape(2.dp)).background(DramaAccent))
                                    Spacer(Modifier.width(8.dp)); Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            items(group, key = { "${it.item.key}#$page" }) { row ->
                                DramaHistoryRow(row, page, onClick = { onItem(row.item, page != 0) }, onDelete = {
                                    when (page) {
                                        0 -> ShortDramaRepository.removeBrowse(row.item.sourceKey, row.item.id)
                                        1 -> ShortDramaRepository.removeHistory(row.item.sourceKey, row.item.id)
                                        else -> ShortDramaRepository.removeFavorite(row.item.sourceKey, row.item.id)
                                    }
                                })
                            }
                        }
                    }
                }
            }
        }
    }
    if (clear >= 0) {
        val label = if (clear == 2) "收藏" else "${labels[clear]}记录"
        AlertDialog(onDismissRequest = { clear = -1 }, title = { Text("清空$label") }, text = { Text("确定要清空所有${label}吗？") },
            dismissButton = { TextButton(onClick = { clear = -1 }) { Text("取消") } },
            confirmButton = { TextButton(onClick = {
                when (clear) { 0 -> ShortDramaRepository.clearBrowse(); 1 -> ShortDramaRepository.clearHistory(); 2 -> ShortDramaRepository.clearFavorites() }
                clear = -1
            }) { Text("确定", color = Color.Red) } })
    }
}

@Composable
private fun DramaHistoryEmpty(page: Int) {
    val title = when (page) { 0 -> "暂无浏览记录"; 1 -> "暂无观看记录"; else -> "暂无收藏" }
    val subtitle = when (page) { 0 -> "推荐页刷到的短剧会出现在这里"; 1 -> "播放过的短剧会出现在这里"; else -> "双击或点击收藏的短剧会出现在这里" }
    val icon = when (page) { 0 -> Icons.Outlined.Explore; 1 -> Icons.Outlined.PlayCircleOutline; else -> Icons.Outlined.StarOutline }
    Box(Modifier.fillMaxSize().padding(bottom = 72.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.clip(CircleShape).background(DramaAccent.copy(alpha = .08f)).padding(24.dp)) {
                Icon(icon, null, Modifier.size(48.dp), tint = DramaAccent.copy(alpha = .4f))
            }
            Spacer(Modifier.height(20.dp)); Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp)); Text(subtitle, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DramaHistoryRow(row: DramaProgress, page: Int, onClick: () -> Unit, onDelete: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val threshold = with(density) { 80.dp.toPx() }
    var drag by remember(row.item.key, page) { mutableFloatStateOf(0f) }
    val delete by rememberUpdatedState(onDelete)
    val sourceName = ApiConfig.get().getSource(row.item.sourceKey)?.name.orEmpty()
    val accent = DramaAccent
    Box(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(10.dp))) {
        Box(Modifier.matchParentSize().background(Color(0xFFEF5350)).clickable { delete() }.padding(end = 20.dp), contentAlignment = Alignment.CenterEnd) {
            Icon(Icons.Rounded.Delete, "删除记录", Modifier.size(20.dp), tint = Color.White)
        }
        Row(Modifier.fillMaxWidth().offset { IntOffset(drag.roundToInt(), 0) }
            .background(MaterialTheme.colorScheme.surface).pointerInput(row.item.key, page) {
                detectHorizontalDragGestures(
                    onHorizontalDrag = { change, amount -> drag = (drag + amount).coerceIn(-threshold * 2f, 0f); if (drag < 0) change.consume() },
                    onDragEnd = { if (drag < -threshold) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); delete() }; drag = 0f },
                    onDragCancel = { drag = 0f },
                )
            }.clickable(onClick = onClick).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(if (page == 1) 72.dp else 60.dp).height(if (page == 1) 96.dp else 80.dp).clip(RoundedCornerShape(6.dp))) {
                DramaPoster(row.item, Modifier.fillMaxSize())
                if (page == 1) {
                    Box(Modifier.align(Alignment.Center).clip(CircleShape).background(Color.Black.copy(alpha = .38f)).padding(5.dp)) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp), tint = Color.White)
                    }
                    if (row.durationMs > 0) LinearProgressIndicator(
                        progress = { (row.positionMs.toFloat() / row.durationMs).coerceIn(0f, 1f) },
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp), color = accent,
                        trackColor = Color.Black.copy(alpha = .26f), gapSize = 0.dp, drawStopIndicator = {},
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(stripDramaHtml(row.item.name), fontSize = 14.sp, fontWeight = if (page == 1) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(if (page == 1) 5.dp else 4.dp))
                if (page == 1) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.PlayCircleOutline, null, Modifier.size(13.dp), tint = accent)
                        Spacer(Modifier.width(3.dp)); Text("看到 ${row.episodeName}", fontSize = 12.sp, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (row.durationMs > 0) { Spacer(Modifier.height(4.dp)); Text("${dramaDuration(row.positionMs)} / ${dramaDuration(row.durationMs)}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                } else if (row.item.remarks.isNotBlank()) {
                    Text(stripDramaHtml(row.item.remarks), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (page == 2) { Icon(Icons.Rounded.Star, null, Modifier.size(13.dp), tint = Color(0xFFFFB300)); Spacer(Modifier.width(3.dp)) }
                    if (page != 2 && sourceName.isNotEmpty()) { HistorySourceTag(sourceName); Spacer(Modifier.width(6.dp)) }
                    Text(dramaTimestamp(row.updatedAt), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (page == 2 && sourceName.isNotEmpty()) { Spacer(Modifier.width(8.dp)); HistorySourceTag(sourceName) }
                }
            }
            if (page != 1) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun HistorySourceTag(name: String) {
    Text(name, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 130.dp).clip(RoundedCornerShape(3.dp)).background(dramaInputColor()).padding(horizontal = 4.dp, vertical = 1.dp))
}

private fun dramaDuration(ms: Long): String = "%02d:%02d".format(ms / 60_000, ms / 1000 % 60)

private fun dramaDateGroup(at: Long): String {
    val today = LocalDate.now()
    val date = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
    return when {
        date == today -> "今天"
        date == today.minusDays(1) -> "昨天"
        ChronoUnit.DAYS.between(date, today) < 7 -> "本周"
        date.year == today.year && date.month == today.month -> "本月"
        else -> "${date.year}年${date.monthValue}月"
    }
}

private fun dramaTimestamp(at: Long): String {
    val value = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
    val date = value.toLocalDate()
    val today = LocalDate.now()
    return when {
        date == today -> value.format(DateTimeFormatter.ofPattern("HH:mm"))
        date == today.minusDays(1) -> "昨天 " + value.format(DateTimeFormatter.ofPattern("HH:mm"))
        date.year == today.year -> "${date.monthValue}月${date.dayOfMonth}日"
        else -> "${date.year}/${date.monthValue}/${date.dayOfMonth}"
    }
}
