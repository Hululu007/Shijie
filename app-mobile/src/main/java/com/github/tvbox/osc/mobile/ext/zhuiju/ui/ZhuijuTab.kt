package com.github.tvbox.osc.mobile.ext.zhuiju.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.EventBusy
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuCalendar
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuCalendarService
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuCandidate
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollow
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuFollowStore
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuMatchStore
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuPlatform
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuUpcoming
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuCleanTitle
import com.github.tvbox.osc.mobile.ext.zhuiju.data.zhuijuFollowKey
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.ui.wallpaper.isActive
import com.github.tvbox.osc.mobile.ui.wallpaper.useLightText
import com.github.tvbox.osc.mobile.ui.wallpaper.textColor
import com.github.tvbox.osc.mobile.ui.wallpaper.secondaryTextColor
import com.github.tvbox.osc.mobile.ui.wallpaper.borderColor
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbShimmer
import kotlinx.coroutines.launch

/** 面板配色：沉浸详情用深色玻璃，浅色主题跟随主题（PeekPro ZhuijuStyle 的移动端两态） */
data class ZhuijuStyle(
    val panel: Color,
    val panelStrong: Color,
    val hairline: Color,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
) {
    companion object {
        /** 壁纸态（PeekPro ZhuijuStyle.wallpaperStyle）：不铺底只留描边，文字随壁纸文字模式 */
        fun ofWallpaper(
            wallpaper: com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperState,
            scheme: androidx.compose.material3.ColorScheme,
        ): ZhuijuStyle {
            val border = wallpaper.borderColor()
            return ZhuijuStyle(
                panel = Color.Transparent,
                panelStrong = (if (wallpaper.useLightText) Color.White else Color.Black).copy(alpha = 0.06f),
                hairline = border,
                divider = border.copy(alpha = if (wallpaper.useLightText) 0.45f else 0.55f),
                textPrimary = wallpaper.textColor(),
                textSecondary = wallpaper.secondaryTextColor(),
                textMuted = wallpaper.secondaryTextColor().copy(alpha = 0.85f),
                accent = if (wallpaper.useLightText) Color(0xFF8AD6FF) else scheme.primary,
            )
        }

        fun of(dark: Boolean, scheme: androidx.compose.material3.ColorScheme): ZhuijuStyle =
            if (dark) {
                ZhuijuStyle(
                    panel = Color(0x59000000),
                    panelStrong = Color(0x70000000),
                    hairline = Color(0x24FFFFFF),
                    divider = Color(0x17FFFFFF),
                    textPrimary = Color.White,
                    textSecondary = Color.White.copy(alpha = 0.70f),
                    textMuted = Color.White.copy(alpha = 0.56f),
                    accent = Color(0xFF8AD6FF),
                )
            } else {
                ZhuijuStyle(
                    panel = scheme.surfaceContainerHighest.copy(alpha = 0.6f),
                    panelStrong = scheme.surfaceContainerHighest.copy(alpha = 0.9f),
                    hairline = scheme.outlineVariant.copy(alpha = 0.6f),
                    divider = scheme.outlineVariant.copy(alpha = 0.4f),
                    textPrimary = scheme.onSurface,
                    textSecondary = scheme.onSurfaceVariant,
                    textMuted = scheme.onSurfaceVariant.copy(alpha = 0.75f),
                    accent = scheme.primary,
                )
            }
    }
}

/** 海报占位，统一圆角与占位底色（PeekPro zhuijuImage） */
@Composable
fun ZhuijuImage(url: String, width: androidx.compose.ui.unit.Dp, height: androidx.compose.ui.unit.Dp, radius: androidx.compose.ui.unit.Dp = 8.dp) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .width(width)
            .height(height)
            .clip(RoundedCornerShape(radius))
            .background(scheme.surfaceContainerHighest),
    ) {
        if (url.isNotEmpty()) {
            AsyncImage(
                model = rememberPicModel(url),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private enum class ZhuijuTabState { Loading, Ready, NotMatched, Error, Searching }

/**
 * 详情页「追更」子页，一比一移植 PeekPro ZhuijuTabView：
 * 匹配（记忆 → 自动 → 手动搜索）+ 日历卡（下一集/后续更新）+ 添加追更。
 */
@Composable
fun ZhuijuTab(
    title: String,
    vodId: String,
    year: String,
    sourceKey: String?,
    isMovieHint: Boolean?,
    tmdbId: String?,
    dark: Boolean,
    showKey: String,
) {
    val scheme = MaterialTheme.colorScheme
    val wallpaper by com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore.state.collectAsStateWithLifecycle()
    val style = if (wallpaper.isActive) {
        ZhuijuStyle.ofWallpaper(wallpaper, scheme)
    } else {
        ZhuijuStyle.of(dark, scheme)
    }
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    var state by remember(showKey) { mutableStateOf(ZhuijuTabState.Loading) }
    var calendar by remember(showKey) { mutableStateOf<ZhuijuCalendar?>(null) }
    var candidates by remember(showKey) { mutableStateOf<List<ZhuijuCandidate>>(emptyList()) }
    var query by remember(showKey) { mutableStateOf(zhuijuCleanTitle(title)) }
    var searching by remember(showKey) { mutableStateOf(false) }
    var followed by remember(showKey) { mutableStateOf(false) }
    // 「换一部」回到 ready 内容的开关
    var backToReady by remember(showKey) { mutableStateOf(false) }

    fun findFollow(cal: ZhuijuCalendar?): ZhuijuFollow? = ZhuijuFollowStore.find(
        tmdbId = tmdbId,
        zhuijuId = cal?.id,
        title = cal?.name ?: title,
        year = cal?.year ?: year,
        sourceKey = sourceKey,
        vodId = vodId,
    )

    fun accept(candidate: ZhuijuCandidate, onDone: (ZhuijuCalendar?) -> Unit) {
        scope.launch {
            ZhuijuMatchStore.save(sourceKey, vodId, candidate)
            val cal = ZhuijuCalendarService.calendar(
                candidate.id,
                isMovie = candidate.isMovie ?: isMovieHint ?: false,
            )
            if (cal == null) {
                state = ZhuijuTabState.Error
                onDone(null)
                return@launch
            }
            calendar = cal
            state = ZhuijuTabState.Ready
            backToReady = false
            followed = findFollow(cal) != null
            // 已追更时顺手刷新缓存里的排期
            findFollow(cal)?.let { follow ->
                ZhuijuFollowStore.update(follow.key) { item ->
                    item.copy(
                        title = cal.name,
                        year = cal.year,
                        poster = cal.poster.ifEmpty { item.poster },
                        area = cal.area,
                        genres = cal.genres.joinToString("/"),
                        chinaTime = cal.chinaTime,
                        platforms = cal.platforms,
                        upcoming = cal.upcoming,
                        calendarFetchedAt = System.currentTimeMillis(),
                    )
                }
            }
            onDone(cal)
        }
    }

    fun autoMatch() {
        state = ZhuijuTabState.Loading
        scope.launch {
            val rawTitle = title.trim()
            val cleaned = zhuijuCleanTitle(rawTitle)
            var result = ZhuijuCalendarService.search(cleaned, year = year, isMovie = isMovieHint)
            // 清洗后没匹配上就再用原标题兜一次
            if (result?.matched == null && cleaned.isNotEmpty() && cleaned != rawTitle) {
                val rawResult = ZhuijuCalendarService.search(rawTitle, year = year, isMovie = isMovieHint)
                if (rawResult?.matched != null) result = rawResult
            }
            when {
                result == null -> state = ZhuijuTabState.Error
                result.matched == null -> {
                    candidates = result.candidates
                    state = ZhuijuTabState.NotMatched
                }
                else -> accept(result.matched) {}
            }
        }
    }

    fun runSearch(keyword: String) {
        val text = keyword.trim()
        if (text.isEmpty() || searching) return
        searching = true
        scope.launch {
            val result = ZhuijuCalendarService.search(text, isMovie = isMovieHint)
            searching = false
            candidates = result?.candidates.orEmpty()
            state = ZhuijuTabState.Searching
            result?.matched?.let { accept(it) {} }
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
        val bindings = if (vodId.isNotEmpty() && !sourceKey.isNullOrEmpty()) {
            listOf(
                com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuBinding(
                    sourceKey = sourceKey,
                    vodId = vodId,
                    vodName = cal.name,
                    source = com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuSourceSnapshot(
                        sourceName = null,
                        sourceKey = sourceKey,
                    ),
                    lastSeenAt = now,
                ),
            )
        } else {
            emptyList()
        }
        ZhuijuFollowStore.upsert(
            ZhuijuFollow(
                key = zhuijuFollowKey(tmdbId, cal.id, cal.name, cal.year),
                title = cal.name,
                year = cal.year,
                poster = cal.poster,
                tmdbId = tmdbId,
                zhuijuId = cal.id,
                isMovie = isMovieHint ?: false,
                area = cal.area,
                genres = cal.genres.joinToString("/"),
                chinaTime = cal.chinaTime,
                platforms = cal.platforms,
                upcoming = cal.upcoming,
                calendarFetchedAt = now,
                addedAt = now,
                updatedAt = now,
                bindings = bindings,
            ),
        )
        followed = true
        Toast.makeText(context, "已加入追更周历", Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(showKey) {
        val saved = ZhuijuMatchStore.get(sourceKey, vodId)
        if (saved != null) {
            accept(saved) {}
        } else {
            autoMatch()
        }
    }

    when (state) {
        ZhuijuTabState.Loading -> ZhuijuCalendarSkeleton(style)

        ZhuijuTabState.Error -> MessagePane(
            style = style,
            icon = { Icon(Icons.Rounded.CloudOff, null, modifier = Modifier.size(44.dp), tint = style.textMuted) },
            title = "追更服务连不上",
            message = "检查高级配置里的服务地址，或稍后重试",
            actionLabel = "重试",
            onAction = { autoMatch() },
            extraActionLabel = "手动搜索",
            onExtraAction = { state = ZhuijuTabState.Searching },
        )

        ZhuijuTabState.NotMatched -> SearchPane(
            style = style,
            hint = "没匹配到「$title」，可以换个名字搜",
            query = query,
            onQueryChange = { query = it },
            searching = searching,
            onSearch = { runSearch(query) },
            candidates = candidates,
            onAccept = { accept(it) {} },
            showBack = calendar != null,
            onBack = { state = ZhuijuTabState.Ready },
        )

        ZhuijuTabState.Searching -> SearchPane(
            style = style,
            hint = "输入剧名搜索追更",
            query = query,
            onQueryChange = { query = it },
            searching = searching,
            onSearch = { runSearch(query) },
            candidates = candidates,
            onAccept = { accept(it) {} },
            showBack = calendar != null,
            onBack = { state = ZhuijuTabState.Ready },
        )

        ZhuijuTabState.Ready -> calendar?.let { cal ->
            ZhuijuCalendarBody(
                calendar = cal,
                style = style,
                isFollowed = followed,
                onToggleFollow = { toggleFollow() },
                onChangeMatch = { backToReady = true; state = ZhuijuTabState.Searching },
            )
        }
    }
}

/** 已匹配后的追更内容（PeekPro ZhuijuCalendarBody） */
@Composable
private fun ZhuijuCalendarBody(
    calendar: ZhuijuCalendar,
    style: ZhuijuStyle,
    isFollowed: Boolean,
    onToggleFollow: () -> Unit,
    onChangeMatch: () -> Unit,
) {
    val next = calendar.next
    val meta = listOf(
        calendar.year,
        calendar.area,
        calendar.genres.take(3).joinToString("/"),
    ).filter { it.isNotEmpty() }.joinToString("  ·  ")
    val platforms = calendar.platforms.map { it.name }.filter { it.isNotEmpty() }.joinToString("  ·  ")

    Column(
        Modifier
            .fillMaxSize()
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 28.dp)
            .verticalScroll(androidx.compose.foundation.rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        // 顶部剧目卡
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(style.panel)
                .border(0.8.dp, style.hairline, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalAlignment = Alignment.Top,
        ) {
            ZhuijuImage(calendar.poster, width = 62.dp, height = 92.dp, radius = 10.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        calendar.name,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 16.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.2.sp,
                        color = style.textPrimary,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (calendar.name.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onChangeMatch)
                                .padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                        ) {
                            Icon(Icons.Rounded.SwapHoriz, null, modifier = Modifier.size(14.dp), tint = style.textMuted)
                            Spacer(Modifier.width(4.dp))
                            Text("换一部", fontSize = 11.5.sp, letterSpacing = 0.2.sp, color = style.textMuted)
                        }
                    }
                }
                if (meta.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(meta, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.2.sp, color = style.textSecondary)
                }
                if (platforms.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(platforms, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 11.5.sp, lineHeight = 16.sp, color = style.textMuted)
                }
                Spacer(Modifier.height(12.dp))
                // 追更按钮
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onToggleFollow)
                        .background(if (isFollowed) Color.Transparent else style.accent.copy(alpha = 0.16f))
                        .border(
                            0.8.dp,
                            if (isFollowed) style.hairline else style.accent.copy(alpha = 0.5f),
                            RoundedCornerShape(10.dp),
                        )
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Icon(
                        if (isFollowed) Icons.Rounded.Check else Icons.Rounded.Add,
                        null,
                        modifier = Modifier.size(14.dp),
                        tint = if (isFollowed) style.textSecondary else style.accent,
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        if (isFollowed) "已追更" else "添加追更",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.2.sp,
                        color = if (isFollowed) style.textSecondary else style.accent,
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        if (next != null) NextPanel(style, calendar, next) else EmptyPanel(style)

        if (calendar.upcoming.size > 1) {
            Spacer(Modifier.height(22.dp))
            Row(Modifier.padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("后续更新", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp, color = style.textMuted)
                Spacer(Modifier.weight(1f))
                calendar.upcomingTotal?.let {
                    Text("共 $it 期", fontSize = 11.5.sp, color = style.textMuted)
                }
            }
            Spacer(Modifier.height(10.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(style.panel)
                    .border(0.8.dp, style.hairline, RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp),
            ) {
                for (i in 1 until calendar.upcoming.size) {
                    UpcomingRow(style, calendar.upcoming[i])
                }
                // 面板脚注
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.CloudQueue, null, modifier = Modifier.size(12.dp), tint = style.textMuted)
                    Spacer(Modifier.width(5.dp))
                    Text("数据来自追更服务", fontSize = 10.5.sp, color = style.textMuted)
                }
            }
        }
    }
}

@Composable
private fun NextPanel(style: ZhuijuStyle, calendar: ZhuijuCalendar, next: ZhuijuUpcoming) {
    val highlight = (next.daysUntil ?: 99) <= 0
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(style.panelStrong)
            .border(0.8.dp, style.hairline, RoundedCornerShape(16.dp))
            .padding(start = 16.dp, top = 13.dp, end = 16.dp, bottom = 15.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (highlight) Icons.Rounded.NotificationsActive else Icons.Rounded.Schedule,
                null,
                modifier = Modifier.size(13.dp),
                tint = if (highlight) style.accent else style.textMuted,
            )
            Spacer(Modifier.width(6.dp))
            Text("下一集", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp, color = style.textMuted)
            Spacer(Modifier.weight(1f))
            if (next.countdownText.isNotEmpty()) {
                Text(
                    next.countdownText,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.2.sp,
                    color = if (highlight) style.accent else style.textSecondary,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(next.dateText, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp, color = style.textPrimary)
            if (next.weekday.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(next.weekday, fontSize = 12.5.sp, color = style.textSecondary)
            }
            if (calendar.chinaTime.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(calendar.chinaTime, fontSize = 12.5.sp, color = style.textSecondary)
            }
        }
        if (next.episodeText.isNotEmpty()) {
            Spacer(Modifier.height(7.dp))
            Text("更新${next.episodeText}", fontSize = 13.sp, color = style.textPrimary.copy(alpha = 0.8f))
        }
    }
}

@Composable
private fun EmptyPanel(style: ZhuijuStyle) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(style.panel)
            .border(0.8.dp, style.hairline, RoundedCornerShape(16.dp))
            .padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Rounded.EventBusy, null, modifier = Modifier.size(24.dp), tint = style.textMuted)
        Spacer(Modifier.height(10.dp))
        Text("暂无后续更新排期", fontSize = 12.5.sp, color = style.textSecondary)
    }
}

@Composable
private fun UpcomingRow(style: ZhuijuStyle, item: ZhuijuUpcoming) {
    val highlight = (item.daysUntil ?: 99) <= 0
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 11.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${item.dateText} ${item.weekday}",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.2.sp,
                color = style.textPrimary,
                modifier = Modifier.width(104.dp),
            )
            Text(
                item.episodeText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 12.5.sp,
                color = style.textSecondary,
                modifier = Modifier.weight(1f),
            )
            if (item.countdownText.isNotEmpty()) {
                Text(item.countdownText, fontSize = 11.5.sp, color = if (highlight) style.accent else style.textMuted)
            }
        }
        androidx.compose.material3.HorizontalDivider(thickness = 0.8.dp, color = style.divider)
    }
}

@Composable
private fun ZhuijuCalendarSkeleton(style: ZhuijuStyle) {
    val base = style.textPrimary.copy(alpha = 0.08f)
    val highlight = style.textPrimary.copy(alpha = 0.18f)
    Column(
        Modifier
            .fillMaxSize()
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 28.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(style.panel)
                .border(0.8.dp, style.hairline, RoundedCornerShape(16.dp))
                .padding(16.dp),
        ) {
            TmdbShimmer(width = 62.dp, height = 92.dp, radius = 10.dp, baseColor = base, highlightColor = highlight)
            Spacer(Modifier.width(14.dp))
            Column {
                TmdbShimmer(width = 132.dp, height = 17.dp, radius = 6.dp, baseColor = base, highlightColor = highlight)
                Spacer(Modifier.height(10.dp))
                TmdbShimmer(width = 96.dp, height = 12.dp, radius = 5.dp, baseColor = base, highlightColor = highlight)
                Spacer(Modifier.height(8.dp))
                TmdbShimmer(width = 148.dp, height = 11.dp, radius = 5.dp, baseColor = base, highlightColor = highlight)
            }
        }
        Spacer(Modifier.height(14.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(style.panelStrong)
                .border(0.8.dp, style.hairline, RoundedCornerShape(16.dp))
                .padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 16.dp),
        ) {
            TmdbShimmer(width = 56.dp, height = 11.dp, radius = 5.dp, baseColor = base, highlightColor = highlight)
            Spacer(Modifier.height(12.dp))
            TmdbShimmer(width = 186.dp, height = 17.dp, radius = 6.dp, baseColor = base, highlightColor = highlight)
            Spacer(Modifier.height(10.dp))
            TmdbShimmer(width = 104.dp, height = 12.dp, radius = 5.dp, baseColor = base, highlightColor = highlight)
        }
        Spacer(Modifier.height(24.dp))
        TmdbShimmer(width = 64.dp, height = 11.dp, radius = 5.dp, baseColor = base, highlightColor = highlight)
        Spacer(Modifier.height(14.dp))
        repeat(4) {
            Row {
                TmdbShimmer(width = 104.dp, height = 12.dp, radius = 5.dp, baseColor = base, highlightColor = highlight)
                Spacer(Modifier.width(16.dp))
                TmdbShimmer(width = 96.dp, height = 12.dp, radius = 5.dp, baseColor = base, highlightColor = highlight)
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun MessagePane(
    style: ZhuijuStyle,
    icon: @Composable () -> Unit,
    title: String,
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    extraActionLabel: String? = null,
    onExtraAction: (() -> Unit)? = null,
) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(start = 24.dp, top = 48.dp, end = 24.dp, bottom = 24.dp)
            .verticalScroll(androidx.compose.foundation.rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        icon()
        Spacer(Modifier.height(16.dp))
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = style.textPrimary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(message, fontSize = 13.sp, lineHeight = 19.sp, color = style.textMuted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        Row {
            Button(onClick = onAction, shape = RoundedCornerShape(20.dp)) { Text(actionLabel) }
            if (extraActionLabel != null && onExtraAction != null) {
                Spacer(Modifier.width(12.dp))
                TextButton(onClick = onExtraAction) { Text(extraActionLabel) }
            }
        }
    }
}

/** 手动搜索面板（未匹配/手动模式共用，PeekPro _buildSearch） */
@Composable
private fun SearchPane(
    style: ZhuijuStyle,
    hint: String,
    query: String,
    onQueryChange: (String) -> Unit,
    searching: Boolean,
    onSearch: () -> Unit,
    candidates: List<ZhuijuCandidate>,
    onAccept: (ZhuijuCandidate) -> Unit,
    showBack: Boolean,
    onBack: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 32.dp)
            .verticalScroll(androidx.compose.foundation.rememberScrollState()),
    ) {
        Text(hint, fontSize = 13.sp, lineHeight = 19.sp, color = style.textMuted)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("剧名", fontSize = 13.sp) },
                textStyle = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.width(10.dp))
            Button(onClick = onSearch, enabled = !searching, shape = RoundedCornerShape(8.dp)) {
                if (searching) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = style.textPrimary)
                } else {
                    Text("搜索")
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        for (candidate in candidates) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onAccept(candidate) }
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ZhuijuImage(candidate.poster, width = 46.dp, height = 68.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        candidate.name,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = style.textPrimary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        listOf(candidate.year, if (candidate.isMovie == true) "电影" else "").filter { it.isNotEmpty() }.joinToString(" · "),
                        fontSize = 12.sp,
                        color = style.textMuted,
                    )
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = style.textMuted)
            }
            Spacer(Modifier.height(10.dp))
        }
        if (showBack) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = onBack) { Text("返回") }
            }
        }
    }
}
