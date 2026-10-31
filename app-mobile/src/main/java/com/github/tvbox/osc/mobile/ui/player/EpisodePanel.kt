package com.github.tvbox.osc.mobile.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.Episode
import com.github.tvbox.osc.mobile.data.PlaySource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

/** 每页 50 集，和 PeekPro 选集面板一致 */
private const val EpisodesPerPage = 50

/**
 * 选集面板，照 PeekPro T4EpisodePanel 一比一还原：
 * 工具栏（合集 + 倒序/跳顶部/跳底部/跳当前/关闭）→ 播放源 chips → 分页 chips → 集数网格。
 * 网格列数按最长集名的目标宽度自适应（60/72/88/104dp），格子高 54、圆角 10。
 * TMDB 或源自带集元数据时改用带剧照/标题/简介的富卡片列表（PeekPro T4Episode 样式）。
 */
@Composable
internal fun EpisodePanel(
    sources: List<PlaySource>,
    sourceIndex: Int,
    episodeIndex: Int,
    onSelectSource: (Int) -> Unit,
    onPickEpisode: (Int) -> Unit,
    onDismiss: () -> Unit,
    episodeMeta: List<com.github.tvbox.osc.mobile.data.EpisodeMeta?> = emptyList(),
    toolbarActions: @Composable () -> Unit = {},
    /** 多画质（PeekPro T4EpisodePanel：播放源条下面一行画质 chips），空则不显示 */
    qualities: List<com.github.tvbox.osc.mobile.data.QualityItem> = emptyList(),
    qualityIndex: Int = 0,
    onSelectQuality: (Int) -> Unit = {},
) {
    if (com.github.tvbox.osc.mobile.ui.theme.isModernUi()) {
        ModernEpisodePanel(
            sources, sourceIndex, episodeIndex, onSelectSource, onPickEpisode, onDismiss,
            episodeMeta, toolbarActions, qualities, qualityIndex, onSelectQuality,
        )
        return
    }
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var reversed by remember { mutableStateOf(false) }
    var page by remember(sourceIndex) { mutableStateOf(0) }
    val gridState = rememberLazyGridState()

    val currentSource = sources.getOrNull(sourceIndex)
    val episodes = currentSource?.episodes.orEmpty()
    val ordering = remember(episodes, reversed) {
        if (reversed) episodes.indices.reversed().toList() else episodes.indices.toList()
    }
    val pageCount = (episodes.size + EpisodesPerPage - 1) / EpisodesPerPage
    val pageItems = remember(ordering, page) {
        ordering.drop(page * EpisodesPerPage).take(EpisodesPerPage)
    }

    // 切线路/翻页后回到顶部
    LaunchedEffect(sourceIndex, page) {
        if (gridState.firstVisibleItemIndex > 0) gridState.scrollToItem(0)
    }

    Column(Modifier.fillMaxSize()) {
        // 工具栏
        Row(
            Modifier
                .fillMaxWidth()
                .height(45.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("合集", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
            Spacer(Modifier.weight(1f))
            ToolbarIcon(
                icon = if (reversed) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                label = if (reversed) "切换为正序" else "切换为倒序",
            ) { reversed = !reversed }
            ToolbarIcon(Icons.Rounded.VerticalAlignTop, "跳至顶部") {
                page = 0
                scope.launch { gridState.animateScrollToItem(0) }
            }
            ToolbarIcon(Icons.Rounded.VerticalAlignBottom, "跳至底部") {
                page = pageCount - 1
                scope.launch {
                    // 翻页后的最后一页条数（pageItems 此时还是旧页，直接按总数算）
                    val lastPageSize = episodes.size - (pageCount - 1) * EpisodesPerPage
                    gridState.animateScrollToItem((lastPageSize - 1).coerceAtLeast(0))
                }
            }
            ToolbarIcon(Icons.Rounded.MyLocation, "跳至当前") {
                val position = ordering.indexOf(episodeIndex)
                if (position >= 0) {
                    page = position / EpisodesPerPage
                    scope.launch {
                        val inPage = position % EpisodesPerPage
                        gridState.animateScrollToItem(inPage)
                    }
                }
            }
            toolbarActions()
            ToolbarIcon(Icons.Rounded.Close, "关闭", tint = scheme.onSurfaceVariant, onClick = onDismiss)
        }

        // 播放源 chips
        if (sources.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 8.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(scheme.surfaceContainerHighest.copy(alpha = 0.5f))
                    .padding(horizontal = 4.dp, vertical = 4.dp)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                sources.forEachIndexed { index, source ->
                    val selected = index == sourceIndex
                    Row(
                        Modifier
                            .padding(end = 8.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) scheme.primaryContainer else Color.Transparent)
                            .clickable {
                                onSelectSource(index)
                                page = 0
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = source.flag.ifBlank { "线路${index + 1}" },
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                        )
                        if (source.episodes.isEmpty()) {
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = scheme.error.copy(alpha = 0.85f),
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }

        // 画质行（PeekPro T4EpisodePanel：播放源条下面，同款条形 chips；单画质不显示）
        if (qualities.size > 1) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 8.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(scheme.surfaceContainerHighest.copy(alpha = 0.5f))
                    .padding(horizontal = 4.dp, vertical = 4.dp)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "画质",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp, end = 4.dp),
                )
                qualities.forEachIndexed { index, quality ->
                    val selected = index == qualityIndex
                    Row(
                        Modifier
                            .padding(end = 8.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) scheme.primaryContainer else Color.Transparent)
                            .clickable { onSelectQuality(index) }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = quality.name,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // 分页 chips（超过 50 集才显示）
        if (episodes.size > EpisodesPerPage) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 8.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(scheme.surfaceContainerHighest.copy(alpha = 0.5f))
                    .padding(horizontal = 4.dp, vertical = 4.dp)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(pageCount) { index ->
                    val start = index * EpisodesPerPage + 1
                    val end = minOf((index + 1) * EpisodesPerPage, episodes.size)
                    val label = if (reversed) {
                        "${episodes.size - end + 1}-${episodes.size - start + 1}"
                    } else {
                        "$start-$end"
                    }
                    val selected = index == page
                    Box(
                        Modifier
                            .padding(end = 8.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) scheme.primaryContainer else Color.Transparent)
                            .clickable { page = index }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = label,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // 集数网格
        if (episodes.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("暂无集数", fontSize = 14.sp, color = scheme.onSurfaceVariant)
            }
            return@Column
        }

        // PeekPro 紧凑网格：每格最大宽 82dp（SliverGridDelegateWithMaxCrossAxisExtent(80/82)）
        val targetWidth = 82f
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            // 有 TMDB 每集元数据 = 富卡片单列（PeekPro 带介绍卡片样式）；否则自适应网格
            val hasMeta = episodeMeta.isNotEmpty() || episodes.any { it.hasVisualMetadata }
            // PeekPro: (width/82).floor() 无上限钳制；列数随面板宽度走，格子才不会变大
            val columns = if (hasMeta) 1 else ((maxWidth.value / targetWidth).toInt())
                .coerceIn(1, Int.MAX_VALUE)
                .coerceAtMost(pageItems.size.coerceAtLeast(1))
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(columns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 7.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(pageItems, key = { it }) { originalIndex ->
                    val episode = episodes[originalIndex]
                    val isCurrent = originalIndex == episodeIndex
                    if (hasMeta) {
                        RichEpisodeCell(
                            episode = episode,
                            fallbackName = episode.name.ifBlank { "第${originalIndex + 1}集" },
                            meta = episodeMeta.getOrNull(originalIndex),
                            isCurrent = isCurrent,
                            onClick = {
                                onPickEpisode(originalIndex)
                                onDismiss()
                            },
                        )
                        return@items
                    }
                    Row(
                        Modifier
                            .height(38.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (isCurrent) scheme.primary.copy(alpha = 0.10f)
                                else scheme.surfaceContainerHighest.copy(alpha = 0.35f),
                            )
                            .border(
                                width = if (isCurrent) 1.5.dp else 0.5.dp,
                                color = if (isCurrent) scheme.primary else scheme.outlineVariant.copy(alpha = 0.35f),
                                shape = RoundedCornerShape(8.dp),
                            )
                            .clickable {
                                onPickEpisode(originalIndex)
                                onDismiss()
                            }
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (isCurrent) {
                            Icon(
                                Icons.Rounded.PlayCircle,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            text = episode.name.ifBlank { "第${originalIndex + 1}集" },
                            fontSize = 13.sp,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCurrent) scheme.primary else scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolbarIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = Modifier.size(32.dp)) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
    }
}


/** 带剧照/标题/简介的富集卡（PeekPro 有 TMDB 元数据时的卡片样式） */
@Composable
private fun RichEpisodeCell(
    episode: Episode,
    fallbackName: String,
    meta: com.github.tvbox.osc.mobile.data.EpisodeMeta?,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val title = episode.name.ifBlank { meta?.name?.takeIf { it.isNotBlank() } ?: fallbackName }
    val epLabel = meta?.episodeNumber?.let { "第${it}集" }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (isCurrent) scheme.primary.copy(alpha = 0.10f)
                else scheme.surfaceContainerHighest.copy(alpha = 0.35f),
            )
            .border(
                width = if (isCurrent) 1.5.dp else 0.5.dp,
                color = if (isCurrent) scheme.primary else scheme.outlineVariant.copy(alpha = 0.35f),
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 100.dp, height = 75.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(scheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            val still = episode.displayImage.ifBlank {
                meta?.stillPath?.takeIf { it.isNotEmpty() }
                    ?.let { com.github.tvbox.osc.mobile.tmdb.TmdbApi.getImageUrl(it, "w300") }.orEmpty()
            }
            if (still.isNotEmpty()) {
                coil3.compose.AsyncImage(
                    model = com.github.tvbox.osc.mobile.ui.image.rememberPicModel(still),
                    contentDescription = title,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    androidx.compose.material.icons.Icons.Rounded.PlayCircle,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = if (epLabel != null) "$epLabel $title" else title,
                fontSize = 13.sp,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                color = if (isCurrent) scheme.primary else scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val description = episode.displaySubtitle.ifBlank { meta?.overview.orEmpty() }
            if (description.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = description,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val metaLine = listOfNotNull(
                meta?.airDate?.takeIf { it.isNotBlank() },
                meta?.runtime?.let { "${it}分钟" },
                meta?.voteAverage?.takeIf { it > 0 }?.let { "★ %.1f".format(it) },
            ).joinToString(" · ")
            if (metaLine.isNotEmpty()) {
                Text(metaLine, fontSize = 10.sp, color = scheme.outline, maxLines = 1)
            }
        }
    }
}
