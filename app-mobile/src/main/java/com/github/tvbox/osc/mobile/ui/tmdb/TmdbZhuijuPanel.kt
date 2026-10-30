package com.github.tvbox.osc.mobile.ui.tmdb

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.zhuiju.ZhuijuCalendar
import com.github.tvbox.osc.mobile.data.zhuiju.ZhuijuCalendarService
import com.github.tvbox.osc.mobile.data.zhuiju.ZhuijuCandidate
import com.github.tvbox.osc.mobile.data.zhuiju.ZhuijuFollow
import com.github.tvbox.osc.mobile.data.zhuiju.ZhuijuFollowStore
import com.github.tvbox.osc.mobile.data.zhuiju.ZhuijuMatchStore
import com.github.tvbox.osc.mobile.data.zhuiju.ZhuijuUpcoming
import com.github.tvbox.osc.mobile.data.zhuiju.zhuijuCleanTitle
import com.github.tvbox.osc.mobile.data.zhuiju.zhuijuFollowKey
import com.github.tvbox.osc.mobile.ui.zhuiju.ZhuijuImage
import kotlinx.coroutines.launch

// PeekPro TmdbZhuijuPanel 的固定配色：白玻璃上白字 + 强调色（深底取值）
private val PanelCardColor = Color(0x14FFFFFF)
private val PanelHairline = Color(0x24FFFFFF)
private val PanelDivider = Color(0x14FFFFFF)
private val PanelTextPrimary = Color(0xEBFFFFFF)
private val PanelTextSecondary = Color(0x8AFFFFFF)
private val PanelTextMuted = Color(0x59FFFFFF)
private val PanelAccent: Color
    @Composable
    @androidx.compose.runtime.ReadOnlyComposable
    get() = com.github.tvbox.osc.mobile.ui.theme.LocalAccentTones.current.dark

/**
 * TMDB 详情页的悬浮磨砂玻璃面板壳（PeekPro _showZhuijuPanel 的 showModalBottomSheet：
 * 无遮罩、竖屏 50% / 横屏 66% 高、圆角 28 白玻璃浮在页面上，点外部关闭）。
 */
@Composable
fun TmdbGlassPanelSheet(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val config = LocalConfiguration.current
    val landscape = config.screenWidthDp > config.screenHeightDp
    val sheetHeight = config.screenHeightDp.dp * if (landscape) 0.66f else 0.5f
    val panelShape = RoundedCornerShape(28.dp)

    Box(
        Modifier
            .fillMaxSize()
            .clickable(onClick = onDismiss),
    ) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                .fillMaxWidth()
                .height(sheetHeight)
                .shadow(elevation = 20.dp, shape = panelShape, ambientColor = Color.Black.copy(alpha = 0.16f), spotColor = Color.Black.copy(alpha = 0.16f))
                .clip(panelShape)
                // 实底深色玻璃（与剧情侧板 0xFF16181D 一致）：磨砂白玻璃在亮图上会看不清字
                .background(Color(0xF214181D))
                .border(1.dp, Color.White.copy(alpha = 0.14f), panelShape)
                // 面板空白处的点击不落到遮罩上
                .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {},
        ) {
            content()
        }
    }
}

/**
 * TMDB 详情页专用追更面板，一比一移植 PeekPro TmdbZhuijuPanel：
 * 候选匹配（自动取第一个）→ 剧目卡 + 下一集卡 + 后续更新列表 + 添加追更。
 */
@Composable
fun TmdbZhuijuPanelContent(
    title: String,
    vodId: String,
    tmdbId: String?,
    sourceKey: String?,
    year: String,
    isMovie: Boolean,
    onDismiss: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    var state by remember { mutableStateOf(PanelState.Loading) }
    var calendar by remember { mutableStateOf<ZhuijuCalendar?>(null) }
    var candidates by remember { mutableStateOf<List<ZhuijuCandidate>>(emptyList()) }
    var query by remember { mutableStateOf(zhuijuCleanTitle(title)) }
    var followed by remember { mutableStateOf(false) }
    var searchHint by remember { mutableStateOf("输入剧名搜索追更") }

    fun findFollow(cal: ZhuijuCalendar?): ZhuijuFollow? = ZhuijuFollowStore.find(
        tmdbId = tmdbId,
        zhuijuId = cal?.id,
        title = cal?.name ?: title,
        year = cal?.year ?: year,
    )

    fun loadCalendar(candidate: ZhuijuCandidate) {
        scope.launch {
            state = PanelState.Loading
            val cal = ZhuijuCalendarService.calendar(candidate.id, isMovie = candidate.isMovie ?: isMovie)
            if (cal == null) {
                searchHint = "取不到这部剧的排期"
                state = PanelState.Error
                return@launch
            }
            ZhuijuMatchStore.save(sourceKey, vodId, candidate)
            calendar = cal
            state = PanelState.Ready
            followed = findFollow(cal) != null
        }
    }

    fun search(keyword: String, autoPick: Boolean = false) {
        val text = keyword.trim()
        if (text.isEmpty()) return
        scope.launch {
            state = PanelState.Loading
            val result = ZhuijuCalendarService.search(text, year = year, isMovie = isMovie)
            val list = result?.candidates.orEmpty()
            val matched = result?.matched ?: (if (autoPick && list.isNotEmpty()) list.first() else null)
            if (matched != null) {
                loadCalendar(matched)
                return@launch
            }
            candidates = list
            searchHint = if (list.isEmpty()) "没匹配到「$title」，换个名字试试" else "选一部对的剧"
            state = PanelState.Candidates
        }
    }

    fun toggleFollow() {
        val cal = calendar ?: return
        val existing = findFollow(cal)
        if (existing != null) {
            ZhuijuFollowStore.remove(existing.key)
            followed = false
            Toast.makeText(context, "已移除追更", Toast.LENGTH_SHORT).show()
            return
        }
        val now = System.currentTimeMillis()
        ZhuijuFollowStore.upsert(
            ZhuijuFollow(
                key = zhuijuFollowKey(tmdbId, cal.id, cal.name, cal.year),
                title = cal.name,
                year = cal.year,
                poster = cal.poster,
                tmdbId = tmdbId,
                zhuijuId = cal.id,
                isMovie = isMovie,
                area = cal.area,
                genres = cal.genres.joinToString("/"),
                chinaTime = cal.chinaTime,
                platforms = cal.platforms,
                upcoming = cal.upcoming,
                calendarFetchedAt = now,
                addedAt = now,
                updatedAt = now,
            ),
        )
        followed = true
        Toast.makeText(context, "已加入追更", Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(Unit) {
        if (!ZhuijuCalendarService.available) {
            state = PanelState.Error
            return@LaunchedEffect
        }
        val saved = ZhuijuMatchStore.get(sourceKey, vodId)
        if (saved != null) {
            val cal = ZhuijuCalendarService.calendar(saved.id, isMovie = saved.isMovie ?: false)
            if (cal != null) {
                calendar = cal
                state = PanelState.Ready
                followed = findFollow(cal) != null
                return@LaunchedEffect
            }
        }
        search(query, autoPick = true)
    }

    Column(Modifier.fillMaxSize()) {
        // 头部：追更 + 换一部 + 关闭
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, top = 10.dp, end = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("追更", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = PanelTextPrimary)
            Spacer(Modifier.weight(1f))
            if (state == PanelState.Ready) {
                Text(
                    "换一部",
                    fontSize = 13.sp,
                    color = PanelTextSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { state = PanelState.Candidates }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, "关闭", tint = PanelTextSecondary, modifier = Modifier.size(20.dp))
            }
        }

        when (state) {
            PanelState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = Color(0x55FFFFFF))
            }

            PanelState.Error -> PanelMessage(
                message = if (ZhuijuCalendarService.available) "取不到追更数据，稍后再试" else "高级配置里还没填追更服务地址",
                onRetry = {
                    scope.launch {
                        state = PanelState.Loading
                        val saved = ZhuijuMatchStore.get(sourceKey, vodId)
                        if (saved != null) {
                            val cal = ZhuijuCalendarService.calendar(saved.id, isMovie = saved.isMovie ?: false)
                            if (cal != null) {
                                calendar = cal
                                state = PanelState.Ready
                                followed = findFollow(cal) != null
                                return@launch
                            }
                        }
                        search(query, autoPick = true)
                    }
                },
                onManualSearch = { state = PanelState.Candidates },
            )

            PanelState.Candidates -> Column(Modifier.fillMaxSize()) {
                Column(Modifier.padding(start = 20.dp, top = 4.dp, end = 20.dp, bottom = 12.dp)) {
                    Text(searchHint, fontSize = 12.5.sp, color = PanelTextSecondary)
                    Spacer(Modifier.height(10.dp))
                    // 搜索框：白玻璃 42dp 圆角 12
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(PanelCardColor)
                            .border(0.8.dp, PanelHairline, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Search, null, tint = PanelTextMuted, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        androidx.compose.foundation.text.BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, color = PanelTextPrimary),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(PanelAccent),
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "搜索",
                            fontSize = 13.sp,
                            color = PanelAccent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { search(query) }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                    }
                }
                if (candidates.isNotEmpty()) {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(candidates.size, key = { "c$it" }) { index ->
                            val candidate = candidates[index]
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(PanelCardColor)
                                    .clickable { loadCalendar(candidate) }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ZhuijuImage(candidate.poster, width = 44.dp, height = 62.dp, radius = 8.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(candidate.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = PanelTextPrimary)
                                    if (candidate.year.isNotEmpty()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(candidate.year, fontSize = 12.sp, color = PanelTextSecondary)
                                    }
                                }
                                Icon(Icons.Rounded.ChevronRight, null, tint = PanelTextMuted, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }

            PanelState.Ready -> calendar?.let { cal ->
                val config = LocalConfiguration.current
                val landscape = config.screenWidthDp > config.screenHeightDp
                if (landscape) {
                    Row(
                        Modifier
                            .fillMaxSize()
                            .padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 20.dp),
                    ) {
                        Column(Modifier.width(260.dp).verticalScroll(rememberScrollState())) {
                            ShowCard(cal, followed, onToggleFollow = { toggleFollow() })
                            Spacer(Modifier.height(14.dp))
                            Text("数据来自追更服务", fontSize = 11.sp, color = PanelTextMuted, modifier = Modifier.padding(start = 4.dp))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(
                            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        ) {
                            NextCard(cal)
                            Spacer(Modifier.height(18.dp))
                            UpcomingList(cal)
                        }
                    }
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 28.dp),
                    ) {
                        item { ShowCard(cal, followed, onToggleFollow = { toggleFollow() }) }
                        item { Spacer(Modifier.height(12.dp)) }
                        item { NextCard(cal) }
                        item { Spacer(Modifier.height(18.dp)) }
                        item { UpcomingList(cal) }
                        item { Spacer(Modifier.height(14.dp)) }
                        item { Text("数据来自追更服务", fontSize = 11.sp, color = PanelTextMuted, modifier = Modifier.padding(start = 4.dp)) }
                    }
                }
            }
        }
    }
}

private enum class PanelState { Loading, Ready, Candidates, Error }

@Composable
private fun PanelMessage(message: String, onRetry: () -> Unit, onManualSearch: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Rounded.CloudOff, null, modifier = Modifier.size(30.dp), tint = PanelTextMuted)
        Spacer(Modifier.height(12.dp))
        Text(message, fontSize = 13.sp, color = PanelTextSecondary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        Row {
            GhostButton("重试", onRetry)
            Spacer(Modifier.width(10.dp))
            GhostButton("手动搜索", onManualSearch)
        }
    }
}

@Composable
private fun GhostButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(PanelCardColor)
            .border(0.8.dp, PanelHairline, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(label, fontSize = 12.5.sp, color = PanelTextSecondary)
    }
}

@Composable
private fun ShowCard(calendar: ZhuijuCalendar, followed: Boolean, onToggleFollow: () -> Unit) {
    val meta = listOf(
        calendar.year,
        calendar.area,
        calendar.genres.take(3).joinToString(" / "),
    ).filter { it.isNotEmpty() }.joinToString("  ·  ")
    val platforms = calendar.platforms.map { it.name }.filter { it.isNotEmpty() }.joinToString("  ·  ")
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(PanelCardColor)
            .border(0.8.dp, PanelHairline, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        ZhuijuImage(calendar.poster, width = 64.dp, height = 92.dp, radius = 10.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(calendar.name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 16.5.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, color = PanelTextPrimary)
            if (meta.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(meta, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.5.sp, color = PanelTextSecondary)
            }
            if (platforms.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(platforms, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = PanelTextMuted)
            }
            Spacer(Modifier.height(10.dp))
            // 追更按钮
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (followed) Color.Transparent else PanelAccent.copy(alpha = 0.16f))
                    .border(0.9.dp, if (followed) PanelHairline else PanelAccent.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                    .clickable(onClick = onToggleFollow)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Icon(
                    if (followed) Icons.Rounded.Check else Icons.Rounded.Add,
                    null,
                    modifier = Modifier.size(15.dp),
                    tint = if (followed) PanelTextSecondary else PanelAccent,
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    if (followed) "已追更" else "添加追更",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (followed) PanelTextSecondary else PanelAccent,
                )
            }
        }
    }
}

@Composable
private fun NextCard(calendar: ZhuijuCalendar) {
    val next = calendar.next
    if (next == null) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(PanelCardColor)
                .border(0.8.dp, PanelHairline, RoundedCornerShape(16.dp))
                .padding(16.dp),
        ) {
            Text("这部剧暂时没有排期", fontSize = 13.sp, color = PanelTextSecondary)
        }
        return
    }
    val today = (next.daysUntil ?: 99) <= 0
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(PanelCardColor)
            .border(0.8.dp, PanelHairline, RoundedCornerShape(16.dp))
            .padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.NotificationsActive, null, modifier = Modifier.size(15.dp), tint = PanelAccent)
            Spacer(Modifier.width(6.dp))
            Text("下一集", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = PanelTextSecondary)
            Spacer(Modifier.weight(1f))
            if (next.countdownText.isNotEmpty()) {
                Text(next.countdownText, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = if (today) PanelAccent else PanelTextSecondary)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(next.dateText, fontSize = 21.sp, fontWeight = FontWeight.Bold, lineHeight = 23.sp, color = PanelTextPrimary)
            Spacer(Modifier.width(10.dp))
            Text(
                listOf(next.weekday, calendar.chinaTime).filter { it.isNotEmpty() }.joinToString(" "),
                fontSize = 12.5.sp,
                color = PanelTextMuted,
                modifier = Modifier.padding(bottom = 2.dp),
            )
        }
        if (next.episodeText.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text("更新${next.episodeText}", fontSize = 13.5.sp, color = PanelTextPrimary)
        }
    }
}

@Composable
private fun UpcomingList(calendar: ZhuijuCalendar) {
    val later = if (calendar.upcoming.size > 1) calendar.upcoming.subList(1, calendar.upcoming.size) else emptyList()
    if (later.isEmpty()) return
    Column {
        Text("后续更新", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = PanelTextMuted, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(PanelCardColor)
                .border(0.8.dp, PanelHairline, RoundedCornerShape(16.dp)),
        ) {
            later.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider(thickness = 0.6.dp, color = PanelDivider)
                UpcomingRow(item)
            }
        }
    }
}

@Composable
private fun UpcomingRow(item: ZhuijuUpcoming) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.width(96.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(item.dateText, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = PanelTextPrimary, modifier = Modifier.weight(1f, fill = false))
            if (item.weekday.isNotEmpty()) {
                Spacer(Modifier.width(6.dp))
                Text(item.weekday, fontSize = 11.5.sp, color = PanelTextMuted)
            }
        }
        Text(item.episodeText, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = PanelTextPrimary, modifier = Modifier.weight(1f))
        Text(item.countdownText, fontSize = 12.sp, color = PanelTextMuted)
    }
}
