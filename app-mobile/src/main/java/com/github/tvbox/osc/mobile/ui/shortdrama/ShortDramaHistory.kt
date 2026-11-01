package com.github.tvbox.osc.mobile.ui.shortdrama

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import com.github.tvbox.osc.mobile.ui.adaptive.tabContentPadding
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
import androidx.compose.ui.graphics.Brush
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
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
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
    val palette = dramaPalette()
    Column(Modifier.fillMaxSize().statusBarsPadding().tabContentPadding()) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                labels.forEachIndexed { index, label ->
                    DramaTab(label, pager.currentPage == index, palette, onClick = { scope.launch { pager.animateScrollToPage(index) } },
                        badge = pages[index].size.takeIf { it > 0 }?.let { if (it > 99) "99+" else "$it" }.orEmpty())
                }
            }
            val current = pager.currentPage
            if (pages[current].isNotEmpty()) Row(Modifier.clip(CircleShape).clickable { clear = current }.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.DeleteSweep, null, Modifier.size(16.dp), tint = palette.secondary)
                Spacer(Modifier.width(3.dp)); Text("清空", fontSize = 13.sp, color = palette.secondary)
            }
        }
        HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
            val rows = pages[page]
            if (rows.isEmpty()) {
                DramaHistoryEmpty(page, palette)
            } else {
                val grouped = remember(rows) { if (page == 2) linkedMapOf("" to rows) else rows.groupBy { dramaDateGroup(it.updatedAt) } }
                // 宽屏时记录列表居中限宽，行不会拉得过长
                LazyColumn(Modifier.fillMaxSize().readableWidth(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomInset + 16.dp)) {
                    grouped.forEach { (label, group) ->
                        if (label.isNotEmpty()) item(key = "date_$label") {
                            Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.secondary,
                                modifier = Modifier.padding(start = 2.dp, top = 12.dp, bottom = 8.dp))
                        }
                        items(group, key = { "${it.item.key}#$page" }) { row ->
                            DramaHistoryRow(row, page, palette, onClick = { onItem(row.item, page != 0) }, onDelete = {
                                when (page) {
                                    0 -> ShortDramaRepository.removeBrowse(row.item.sourceKey, row.item.id)
                                    1 -> ShortDramaRepository.removeHistory(row.item.sourceKey, row.item.id)
                                    else -> ShortDramaRepository.removeFavorite(row.item.sourceKey, row.item.id)
                                }
                            })
                        }
                    }
                    item(key = "hint") {
                        Text("左滑可删除单条记录", Modifier.fillMaxWidth().padding(vertical = 14.dp), fontSize = 11.5.sp,
                            color = palette.tertiary, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
    }
    if (clear >= 0) {
        val label = if (clear == 2) "收藏" else "${labels[clear]}记录"
        BaseThemeOverlay {
            val sheet = dramaSheetPalette()
            AlertDialog(onDismissRequest = { clear = -1 }, containerColor = sheet.background, titleContentColor = sheet.text, textContentColor = sheet.secondary,
                shape = RoundedCornerShape(18.dp),
                title = { Text("清空$label", fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
                text = { Text("将清空全部 ${pages[clear].size} 条${label}，此操作无法撤销。", fontSize = 14.sp, lineHeight = 20.sp) },
                dismissButton = { TextButton(onClick = { clear = -1 }) { Text("取消", color = sheet.secondary) } },
                confirmButton = { TextButton(onClick = {
                    when (clear) { 0 -> ShortDramaRepository.clearBrowse(); 1 -> ShortDramaRepository.clearHistory(); 2 -> ShortDramaRepository.clearFavorites() }
                    clear = -1
                }) { Text("清空", color = DramaDanger, fontWeight = FontWeight.SemiBold) } })
        }
    }
}

@Composable
private fun DramaHistoryEmpty(page: Int, palette: DramaPalette) {
    val title = when (page) { 0 -> "还没有浏览记录"; 1 -> "还没有观看记录"; else -> "还没有收藏" }
    val subtitle = when (page) { 0 -> "在推荐页刷到的短剧会出现在这里"; 1 -> "看过的短剧会记住进度，方便接着看"; else -> "在推荐页双击视频，或点右侧收藏按钮" }
    val icon = when (page) { 0 -> Icons.Outlined.Explore; 1 -> Icons.Outlined.PlayCircleOutline; else -> Icons.Outlined.StarOutline }
    Box(Modifier.fillMaxSize().padding(bottom = 72.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(88.dp).clip(CircleShape).background(palette.accentSoft), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(40.dp), tint = palette.accent.copy(alpha = .75f))
            }
            Spacer(Modifier.height(18.dp)); Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.text)
            Spacer(Modifier.height(6.dp)); Text(subtitle, fontSize = 13.sp, color = palette.secondary)
        }
    }
}

@Composable
private fun DramaHistoryRow(row: DramaProgress, page: Int, palette: DramaPalette, onClick: () -> Unit, onDelete: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val threshold = with(density) { 80.dp.toPx() }
    var drag by remember(row.item.key, page) { mutableFloatStateOf(0f) }
    val delete by rememberUpdatedState(onDelete)
    val sourceName = ApiConfig.get().getSource(row.item.sourceKey)?.name.orEmpty()
    val shape = RoundedCornerShape(12.dp)
    // Wallpaper rows are translucent glass; while dragging they turn solid so the red delete layer
    // does not bleed through the row face.
    val face = when {
        !palette.wallpaper -> palette.background
        drag < 0f -> if (palette.lightContent) Color(0xFF1C1C21) else Color.White
        else -> palette.card
    }
    Box(Modifier.fillMaxWidth().padding(bottom = if (palette.wallpaper) 10.dp else 4.dp).clip(shape)) {
        if (drag < 0f) Box(Modifier.matchParentSize().background(DramaDanger).clickable { delete() }.padding(end = 22.dp), contentAlignment = Alignment.CenterEnd) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.Delete, "删除记录", Modifier.size(20.dp), tint = Color.White)
                Text("删除", fontSize = 11.sp, color = Color.White)
            }
        }
        Row(Modifier.fillMaxWidth().offset { IntOffset(drag.roundToInt(), 0) }
            .background(face)
            .pointerInput(row.item.key, page) {
                detectHorizontalDragGestures(
                    onHorizontalDrag = { change, amount -> drag = (drag + amount).coerceIn(-threshold * 2f, 0f); if (drag < 0) change.consume() },
                    onDragEnd = { if (drag < -threshold) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); delete() }; drag = 0f },
                    onDragCancel = { drag = 0f },
                )
            }.clickable(onClick = onClick).padding(horizontal = if (palette.wallpaper) 10.dp else 0.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(if (page == 1) 116.dp else 70.dp).aspectRatio(if (page == 1) 1.4f else .72f).clip(RoundedCornerShape(8.dp))) {
                DramaPoster(row.item, Modifier.fillMaxSize())
                if (page == 1) {
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .55f)))))
                    Box(Modifier.align(Alignment.Center).size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = .4f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp), tint = Color.White)
                    }
                    if (row.durationMs > 0) Text("${dramaDuration(row.positionMs)}/${dramaDuration(row.durationMs)}",
                        Modifier.align(Alignment.BottomEnd).padding(end = 5.dp, bottom = 6.dp), fontSize = 9.5.sp, lineHeight = 11.sp,
                        color = Color.White, style = DramaVideoText)
                    if (row.durationMs > 0) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.5.dp).background(Color.White.copy(alpha = .25f))) {
                        Box(Modifier.fillMaxWidth((row.positionMs.toFloat() / row.durationMs).coerceIn(0f, 1f)).fillMaxHeight().background(palette.accent))
                    }
                }
                if (row.item.yearTag.isNotEmpty()) DramaHotTag(row.item.yearTag, Modifier.align(Alignment.TopStart))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stripDramaHtml(row.item.name), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = palette.text,
                    maxLines = if (page == 1) 1 else 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(5.dp))
                if (page == 1) {
                    Text("看到 ${row.episodeName.ifBlank { "第${row.episodeIndex + 1}集" }}", fontSize = 12.5.sp, color = palette.accent,
                        fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else if (row.item.remarks.isNotBlank()) {
                    Text(stripDramaHtml(row.item.remarks), fontSize = 12.5.sp, color = palette.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (page == 2) { Icon(Icons.Rounded.Star, null, Modifier.size(13.dp), tint = DramaFavorite); Spacer(Modifier.width(4.dp)) }
                    Text(listOf(dramaTimestamp(row.updatedAt), sourceName).filter { it.isNotEmpty() }.joinToString(" · "),
                        fontSize = 11.5.sp, color = palette.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(8.dp))
            if (page == 1) DramaOutlineButton("续播", palette.accent, onClick)
            else Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = palette.tertiary)
        }
    }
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
