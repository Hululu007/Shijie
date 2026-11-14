package com.github.tvbox.osc.mobile.ext.zhuiju.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.rememberCoroutineScope
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuCalendarService
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollow
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollowStore
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuWeek
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuWeekDay
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuWeekEntry
import com.github.tvbox.osc.mobile.ext.zhuiju.data.buildZhuijuWeek
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuFollowsWithoutSchedule
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuWeekStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger
import java.util.Calendar
import com.github.tvbox.osc.mobile.ui.adaptive.tabContentPadding

/**
 * 追更周历：
 * 窄屏选中一天看更新，左右滑切周；点击条目续播，长按弹操作。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZhuijuWeekScreen(
    onResume: (ZhuijuFollow) -> Unit,
    contentPadding: androidx.compose.foundation.layout.PaddingValues = androidx.compose.foundation.layout.PaddingValues(0.dp),
) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminanceCompat()
    val style = ZhuijuStyle.of(dark, scheme)
    val context = LocalContext.current

    val revision by ZhuijuFollowStore.revision.collectAsState()
    val follows = remember(revision) { ZhuijuFollowStore.all() }

    var weekOffset by remember { mutableIntStateOf(0) }
    var selectedDay by remember { mutableStateOf<Int?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var actionsFor by remember { mutableStateOf<ZhuijuFollow?>(null) }

    val today = remember { Calendar.getInstance() }
    val weekStart = remember(weekOffset) {
        zhuijuWeekStart(today).apply { add(Calendar.DAY_OF_MONTH, 7 * weekOffset) }
    }
    val week = remember(revision, weekStart) { buildZhuijuWeek(follows, weekStart) }
    val undated = remember(revision) { zhuijuFollowsWithoutSchedule(follows) }

    suspend fun refreshOne(follow: ZhuijuFollow) {
        try {
            var showId = follow.zhuijuId
            var isMovie = follow.isMovie
            if (showId.isNullOrEmpty()) {
                val result = ZhuijuCalendarService.search(
                    follow.title,
                    year = follow.year,
                    isMovie = if (follow.isMovie) true else null,
                )
                val matched = result?.matched ?: return
                showId = matched.id
                isMovie = matched.isMovie ?: isMovie
            }
            val calendar = ZhuijuCalendarService.calendar(showId, isMovie = isMovie) ?: return
            ZhuijuFollowStore.update(follow.key) { item ->
                item.copy(
                    zhuijuId = showId,
                    isMovie = isMovie,
                    poster = calendar.poster.ifEmpty { item.poster },
                    area = calendar.area,
                    genres = calendar.genres.joinToString("/"),
                    chinaTime = calendar.chinaTime,
                    platforms = calendar.platforms,
                    upcoming = calendar.upcoming,
                    calendarFetchedAt = System.currentTimeMillis(),
                )
            }
        } catch (e: Exception) {
            android.util.Log.w("Zhuiju", "刷新排期失败 ${follow.title}: ${e.message}")
        }
    }

    val scope = rememberCoroutineScope()

    fun refreshSchedules(force: Boolean) {
        if (refreshing) return
        val targets = follows.filter { force || isStale(it) }
        if (targets.isEmpty()) {
            if (force) Toast.makeText(context, "排期都是最新的", Toast.LENGTH_SHORT).show()
            return
        }
        refreshing = true
        scope.launch {
            // 低并发刷新排期：2 个 worker、每个间隔 300ms
            val mutex = Mutex()
            val cursor = AtomicInteger(0)
            coroutineScope {
                repeat(2) {
                    launch {
                        while (true) {
                            val index = mutex.withLock { if (cursor.get() < targets.size) cursor.getAndIncrement() else break }
                            refreshOne(targets[index])
                            delay(300)
                        }
                    }
                }
            }
            refreshing = false
        }
    }

    LaunchedEffect(Unit) {
        // 进页面只补过期的
        val targets = follows.filter { isStale(it) }
        if (targets.isNotEmpty()) {
            refreshing = true
            for (follow in targets) {
                refreshOne(follow)
                delay(300)
            }
            refreshing = false
        }
    }

    val selected = resolveSelectedDay(week, today, selectedDay)
    val day = week.days[selected]
    val isToday = day.isSameDay(today)
    val navigationListState = androidx.compose.foundation.lazy.rememberLazyListState()
    com.github.tvbox.osc.mobile.ui.adaptive.NavigationScrollToTop(navigationListState)

    Box(
        Modifier
            .fillMaxSize()
            .background(scheme.background),
    ) {
        val layout = com.github.tvbox.osc.mobile.ui.adaptive.windowLayout()
        // 宽屏（平板/折叠屏/横屏）当天更新两列并排
        val entryColumns = if (layout.widthDp >= 700) 2 else 1
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .tabContentPadding()
                .padding(
                    bottom = com.github.tvbox.osc.mobile.ui.adaptive.bottomNavClearance(contentPadding.calculateBottomPadding()),
                ),
        ) {
            if (follows.isEmpty()) {
                EmptyState(style)
            } else {
                // 顶部：上一周 / 周信息 / 回到今天 / 下一周 / 刷新
                Header(
                    style = style,
                    week = week,
                    weekOffset = weekOffset,
                    followCount = follows.size,
                    refreshing = refreshing,
                    onPrev = { weekOffset -= 1; selectedDay = null },
                    onNext = { weekOffset += 1; selectedDay = null },
                    onToday = { weekOffset = 0; selectedDay = null },
                    onRefresh = { refreshSchedules(force = true) },
                )
                // 日期选择条
                DayStrip(style, week, today, selected) { selectedDay = it }
                Spacer(Modifier.height(6.dp))
                // 当天内容：左右滑切周
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(weekOffset) {
                            detectHorizontalDragGestures { change, dragAmount ->
                                change.consume()
                                if (dragAmount < -60) {
                                    weekOffset += 1; selectedDay = null
                                } else if (dragAmount > 60) {
                                    weekOffset -= 1; selectedDay = null
                                }
                            }
                        },
                ) {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        state = navigationListState,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            start = 16.dp, top = 4.dp, end = 16.dp,
                            bottom = if (com.github.tvbox.osc.mobile.ui.adaptive.LocalBottomNavigationInset.current != null) 16.dp
                                else if (layout.landscape) 24.dp else 96.dp,
                        ),
                    ) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (isToday) "今天" else day.weekdayLabel,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.2.sp,
                                    color = if (isToday) style.accent else style.textPrimary,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(day.monthDayText, fontSize = 12.sp, color = style.textMuted)
                                Spacer(Modifier.weight(1f))
                                if (day.entries.isNotEmpty()) {
                                    Text("${day.entries.size} 部更新", fontSize = 11.5.sp, color = style.textMuted)
                                }
                            }
                        }
                        item { Spacer(Modifier.height(10.dp)) }
                        if (day.entries.isEmpty()) {
                            item { EmptyDay(style, week) }
                        } else {
                            val rows = day.entries.chunked(entryColumns)
                            items(rows.size, key = { "e$it" }) { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    rows[row].forEach { entry ->
                                        Box(Modifier.weight(1f)) {
                                            EntryCard(style, entry, onResume = onResume, onLongPress = { actionsFor = entry.follow })
                                        }
                                    }
                                    // 末行不满时补位，卡片宽度与上一行一致
                                    repeat(entryColumns - rows[row].size) { Spacer(Modifier.weight(1f)) }
                                }
                                Spacer(Modifier.height(10.dp))
                            }
                        }
                        if (isToday && undated.isNotEmpty()) {
                            item {
                                Spacer(Modifier.height(14.dp))
                                UndatedSection(style, undated, onActions = { actionsFor = it })
                            }
                        }
                    }
                }
            }
        }

        // 操作面板：继续看 / 移除追更
        actionsFor?.let { follow ->
            BaseThemeOverlay {
            val scheme = MaterialTheme.colorScheme
            ModalBottomSheet(
                onDismissRequest = { actionsFor = null },
                containerColor = scheme.surface,
            ) {
                Column(Modifier.padding(bottom = 24.dp)) {
                    Text(
                        follow.title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
                    )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                actionsFor = null
                                onResume(follow)
                            }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.PlayCircle, null, tint = scheme.primary)
                        Spacer(Modifier.width(16.dp))
                        Text("继续看", fontSize = 15.sp, color = scheme.onSurface)
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                actionsFor = null
                                ZhuijuFollowStore.remove(follow.key)
                                Toast.makeText(context, "已移除追更", Toast.LENGTH_SHORT).show()
                            }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, null, tint = scheme.onSurfaceVariant)
                        Spacer(Modifier.width(16.dp))
                        Text("移除追更", fontSize = 15.sp, color = scheme.onSurface)
                    }
                }
            }
            }
        }
    }
}

private fun isStale(follow: ZhuijuFollow): Boolean {
    val fetched = follow.calendarFetchedAt ?: return true
    return System.currentTimeMillis() - fetched > 6 * 3600_000L
}

private fun resolveSelectedDay(week: ZhuijuWeek, today: Calendar, explicit: Int?): Int {
    if (explicit != null) return explicit.coerceIn(0, week.days.size - 1)
    val todayIndex = week.days.indexOfFirst { it.isSameDay(today) }
    if (todayIndex >= 0) return todayIndex
    val firstWithEntries = week.days.indexOfFirst { it.entries.isNotEmpty() }
    return if (firstWithEntries >= 0) firstWithEntries else 0
}

private fun Color.luminanceCompat(): Boolean = (red + green + blue) / 3f < 0.5f

@Composable
private fun Header(
    style: ZhuijuStyle,
    week: ZhuijuWeek,
    weekOffset: Int,
    followCount: Int,
    refreshing: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
    onRefresh: () -> Unit,
) {
    val offsetLabel = when {
        weekOffset == 0 -> "本周"
        weekOffset == 1 -> "下周"
        weekOffset == -1 -> "上周"
        weekOffset > 0 -> "$weekOffset 周后"
        else -> "${-weekOffset} 周前"
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 10.dp, end = 4.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onPrev) {
            Icon(Icons.AutoMirrored.Rounded.NavigateBefore, "上一周", tint = style.textSecondary)
        }
        Column(Modifier.weight(1f)) {
            Text(
                week.rangeText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.2.sp,
                color = style.textPrimary,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "$offsetLabel · ${week.entryCount} 部更新 · 共追更 $followCount 部",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 11.5.sp,
                color = style.textMuted,
            )
        }
        if (weekOffset != 0) {
            Box(
                Modifier
                    .padding(end = 6.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onToday)
                    .background(style.accent.copy(alpha = 0.16f))
                    .border(0.8.dp, style.accent.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text("回到今天", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = style.accent)
            }
        }
        IconButton(onClick = onRefresh, enabled = !refreshing) {
            if (refreshing) {
                androidx.compose.material3.CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = style.accent,
                )
            } else {
                Icon(Icons.Rounded.Refresh, "刷新排期", tint = style.textSecondary)
            }
        }
    }
}

/** 日期选择条：今天/明天/周几 + 日期 + 更新点，七等分铺满 */
@Composable
private fun DayStrip(
    style: ZhuijuStyle,
    week: ZhuijuWeek,
    today: Calendar,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, top = 2.dp, end = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        week.days.forEachIndexed { index, day ->
            val isSelected = index == selected
            val isToday = day.isSameDay(today)
            val hasEntries = day.entries.isNotEmpty()
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onSelect(index) }
                    .background(if (isSelected) style.accent.copy(alpha = 0.14f) else style.panel)
                    .border(
                        0.8.dp,
                        if (isSelected) style.accent.copy(alpha = 0.5f) else style.hairline,
                        RoundedCornerShape(14.dp),
                    )
                    .padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    if (isToday) "今天" else day.weekdayLabel.removePrefix("周"),
                    fontSize = 11.sp,
                    fontWeight = if (isSelected || isToday) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSelected || isToday) style.accent else style.textMuted,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "${day.date.get(java.util.Calendar.DAY_OF_MONTH)}",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isSelected) style.accent else style.textPrimary,
                )
                Spacer(Modifier.height(5.dp))
                Box(
                    Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(if (hasEntries) (if (isSelected) style.accent else style.textMuted) else Color.Transparent),
                )
            }
        }
    }
}

/** 窄屏当天的条目 */
@Composable
private fun EntryCard(
    style: ZhuijuStyle,
    entry: ZhuijuWeekEntry,
    onResume: (ZhuijuFollow) -> Unit,
    onLongPress: () -> Unit,
) {
    val follow = entry.follow
    val record = follow.lastPlay
    val progress = record?.progress
    val meta = listOf(
        entry.upcoming.episodeText,
        follow.chinaTime,
        follow.platforms.firstOrNull()?.name.orEmpty(),
    ).filter { it.isNotEmpty() }.joinToString("  ·  ")

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(style.panel)
            .border(0.8.dp, style.hairline, RoundedCornerShape(14.dp))
            .combinedClickableCompat(onClick = { onResume(follow) }, onLongClick = onLongPress)
            .padding(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        ZhuijuImage(follow.poster, width = 52.dp, height = 74.dp, radius = 10.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                follow.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.2.sp,
                color = style.textPrimary,
            )
            Spacer(Modifier.height(6.dp))
            Text(meta, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.5.sp, color = style.textMuted)
            Spacer(Modifier.height(8.dp))
            if (record != null) {
                Text(
                    if (progress == null) "看到${record.episodeText}" else "看到${record.episodeText} · ${(progress * 100).toInt()}%",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 11.sp,
                    color = style.textSecondary,
                )
                if (progress != null) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { progress.toFloat() },
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                        trackColor = style.hairline,
                        color = style.accent,
                    )
                }
            } else {
                Text("还没看过", fontSize = 11.sp, color = style.textMuted)
            }
        }
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(style.accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(22.dp), tint = style.accent)
        }
    }
}

@Composable
private fun EmptyDay(style: ZhuijuStyle, week: ZhuijuWeek) {
    val hasAnyEntry = week.entryCount > 0
    Column(
        Modifier.fillMaxWidth().padding(vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Rounded.EventAvailable, null, modifier = Modifier.size(32.dp), tint = style.textMuted)
        Spacer(Modifier.height(12.dp))
        Text("这天没有更新", fontSize = 13.5.sp, color = style.textSecondary)
        Spacer(Modifier.height(6.dp))
        Text(
            if (hasAnyEntry) "点点上面其他日子看看" else "这一周都没有更新",
            fontSize = 11.5.sp,
            color = style.textMuted,
        )
    }
}

/** 暂无排期的追更 */
@Composable
private fun UndatedSection(style: ZhuijuStyle, undated: List<ZhuijuFollow>, onActions: (ZhuijuFollow) -> Unit) {
    Column {
        Text("暂无排期", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp, color = style.textMuted)
        Spacer(Modifier.height(8.dp))
        undated.forEach { follow ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(style.panel)
                    .border(0.8.dp, style.hairline, RoundedCornerShape(12.dp))
                    .combinedClickableCompat(onClick = {}, onLongClick = { onActions(follow) })
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ZhuijuImage(follow.poster, width = 32.dp, height = 46.dp, radius = 6.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    follow.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 13.sp,
                    color = style.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { onActions(follow) }) {
                    Icon(Icons.Rounded.MoreHoriz, null, modifier = Modifier.size(18.dp), tint = style.textMuted)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun EmptyState(style: ZhuijuStyle) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 24.dp, top = 64.dp, end = 24.dp, bottom = 96.dp),
    ) {
        item {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Rounded.CalendarMonth, null, modifier = Modifier.size(44.dp), tint = style.textMuted)
                Spacer(Modifier.height(16.dp))
                Text("还没有追更的剧", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = style.textPrimary, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text(
                    "在任意剧集详情页的「追更」子页点「添加追更」，\n这里就会按一周排好它们的更新时间。",
                    fontSize = 12.5.sp,
                    lineHeight = 20.sp,
                    color = style.textSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** combinedClickable 需要 ExperimentalFoundationApi，这里统一包一层 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit, onLongClick: () -> Unit): Modifier =
    this.combinedClickable(onClick = onClick, onLongClick = onLongClick)
