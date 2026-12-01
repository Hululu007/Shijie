package com.github.tvbox.osc.mobile.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.EpisodeDisplayMode
import com.github.tvbox.osc.mobile.data.episodeLabel
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.ui.detail.ModernEpisodeCard
import com.github.tvbox.osc.mobile.data.EpisodeMeta
import com.github.tvbox.osc.mobile.data.PlaySource
import com.github.tvbox.osc.mobile.data.QualityItem
import com.github.tvbox.osc.mobile.ui.detail.ModernRichEpisodeCell
import com.github.tvbox.osc.mobile.ui.modern.EqualizerBars
import com.github.tvbox.osc.mobile.ui.modern.ModernChip
import com.github.tvbox.osc.mobile.ui.modern.ModernIconButton
import com.github.tvbox.osc.mobile.ui.modern.ModernIcons
import com.github.tvbox.osc.mobile.ui.modern.modernClick
import com.github.tvbox.osc.mobile.ui.modern.modernPalette
import kotlinx.coroutines.launch

private const val PerPage = 50

/** 选集面板现代版：粗标题 + 集数、圆形工具钮、线路/画质/分页胶囊行、强调色选中格（带律动条） */
@Composable
internal fun ModernEpisodePanel(
    sources: List<PlaySource>,
    sourceIndex: Int,
    episodeIndex: Int,
    onSelectSource: (Int) -> Unit,
    onPickEpisode: (Int) -> Unit,
    onDismiss: () -> Unit,
    episodeMeta: List<EpisodeMeta?>,
    toolbarActions: @Composable () -> Unit,
    qualities: List<QualityItem>,
    qualityIndex: Int,
    onSelectQuality: (Int) -> Unit,
    displayMode: EpisodeDisplayMode?,
    modeButton: @Composable () -> Unit,
) {
    val palette = modernPalette()
    val scope = rememberCoroutineScope()
    // 长按集数看完整集名
    var fullName by remember { mutableStateOf<Pair<String, String>?>(null) }
    var reversed by remember { mutableStateOf(false) }
    var page by remember(sourceIndex) { mutableIntStateOf(0) }
    val gridState = rememberLazyGridState()
    val episodes = sources.getOrNull(sourceIndex)?.episodes.orEmpty()
    val ordering = remember(episodes, reversed) { if (reversed) episodes.indices.reversed().toList() else episodes.indices.toList() }
    val pageCount = (episodes.size + PerPage - 1) / PerPage
    val pageItems = remember(ordering, page) { ordering.drop(page * PerPage).take(PerPage) }
    LaunchedEffect(sourceIndex, page) { if (gridState.firstVisibleItemIndex > 0) gridState.scrollToItem(0) }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().testTag("playerEpisodePanel")) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text("选集", color = palette.label, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                if (episodes.isNotEmpty()) Text("  共 ${episodes.size} 集", color = palette.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            modeButton()
            val tool: @Composable (androidx.compose.ui.graphics.vector.ImageVector, String, Boolean, () -> Unit) -> Unit = { icon, label, active, click ->
                ModernIconButton(icon, label, onClick = click, size = 32.dp, iconSize = 16.dp, tint = if (active) palette.onAccent else palette.label, background = if (active) palette.accent else null)
                Spacer(Modifier.width(6.dp))
            }
            tool(ModernIcons.Sort, if (reversed) "切换为正序" else "切换为倒序", reversed) { reversed = !reversed }
            tool(Icons.Rounded.VerticalAlignTop, "跳至顶部", false) {
                page = 0
                scope.launch { gridState.animateScrollToItem(0) }
            }
            tool(Icons.Rounded.VerticalAlignBottom, "跳至底部", false) {
                page = (pageCount - 1).coerceAtLeast(0)
                scope.launch { gridState.animateScrollToItem((episodes.size - (pageCount - 1) * PerPage - 1).coerceAtLeast(0)) }
            }
            tool(ModernIcons.Locate, "跳至当前", false) {
                val position = ordering.indexOf(episodeIndex)
                if (position >= 0) {
                    page = position / PerPage
                    scope.launch { gridState.animateScrollToItem(position % PerPage) }
                }
            }
            toolbarActions()
            ModernIconButton(ModernIcons.Close, "关闭", onClick = onDismiss, size = 30.dp, iconSize = 15.dp, tint = palette.secondary)
        }
        if (sources.isNotEmpty()) ChipRow {
            items(sources.size) { index ->
                val source = sources[index]
                ModernChip(
                    source.flag.ifBlank { "线路${index + 1}" },
                    index == sourceIndex,
                    onClick = {
                        onSelectSource(index)
                        page = 0
                    },
                    trailing = if (source.episodes.isEmpty()) ({
                        Icon(Icons.Rounded.WarningAmber, contentDescription = "无剧集", tint = Color(0xFFFF9F0A), modifier = Modifier.size(14.dp))
                    }) else null,
                )
            }
        }
        if (qualities.size > 1) ChipRow {
            items(qualities.size) { index -> ModernChip(qualities[index].name, index == qualityIndex, onClick = { onSelectQuality(index) }) }
        }
        if (episodes.size > PerPage) ChipRow {
            items(pageCount) { index ->
                val start = index * PerPage + 1
                val end = minOf((index + 1) * PerPage, episodes.size)
                val label = if (reversed) "${episodes.size - end + 1}-${episodes.size - start + 1}" else "$start-$end"
                ModernChip(label, index == page, onClick = { page = index }, height = 30.dp)
            }
        }
        if (episodes.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("暂无集数", color = palette.secondary, fontSize = 15.sp)
            }
            return@Column
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
            val automaticCards = displayMode == null && (episodeMeta.isNotEmpty() || episodes.any { it.hasVisualMetadata })
            val columns = episodePanelColumns(displayMode, automaticCards, episodes, maxWidth, pageItems.size, fontSize = 13.5.sp, extra = 30.dp)
            LazyVerticalGrid(
                state = gridState,
                columns = columns,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(pageItems, key = { it }) { original ->
                    val episode = episodes[original]
                    val current = original == episodeIndex
                    val pick = {
                        onPickEpisode(original)
                        onDismiss()
                    }
                    val meta = episodeMeta.getOrNull(original)
                    if (displayMode == EpisodeDisplayMode.TMDB && meta != null) {
                        ModernEpisodeCard(
                            title = displayMode.episodeLabel(episode, original, meta),
                            description = meta.overview.orEmpty(), still = TmdbApi.getImageUrl(meta.stillPath, "w300"),
                            selected = current, playing = { true }, onClick = pick,
                        )
                    } else if (automaticCards) {
                        ModernRichEpisodeCell(episode, episode.name.ifBlank { "第${original + 1}集" }, meta, current, { true }, pick)
                    } else {
                        Row(
                            Modifier
                                .height(40.dp)
                                .modernClick(
                                    pressed = 0.94f,
                                    onLongClick = {
                                        fullName = "第 ${original + 1} 集" to
                                            episode.name.ifBlank { "第${original + 1}集" }
                                    },
                                    onClick = pick,
                                )
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (current) palette.accent else palette.fill)
                                .padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = if (displayMode == EpisodeDisplayMode.SOURCE) Arrangement.Start else Arrangement.Center,
                        ) {
                            if (current) {
                                EqualizerBars(palette.onAccent)
                                Spacer(Modifier.width(5.dp))
                            }
                            Text(
                                displayMode?.episodeLabel(episode, original, meta)
                                    ?: com.github.tvbox.osc.mobile.data.EpisodeNumber.label(episode.name, original),
                                color = if (current) palette.onAccent else palette.label,
                                fontSize = 13.5.sp,
                                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                softWrap = false,
                                overflow = if (current) TextOverflow.Clip else TextOverflow.Ellipsis,
                                textAlign = if (displayMode == EpisodeDisplayMode.SOURCE) TextAlign.Start else TextAlign.Center,
                                // 只有正在播的那集跑马灯，其余保持截断
                                modifier = if (current) Modifier.basicMarquee() else Modifier,
                            )
                        }
                    }
                }
            }
        }
    }
    fullName?.let { (label, name) -> EpisodeNameCard(label, name) { fullName = null } }
    }
}

@Composable
private fun ChipRow(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LazyRow(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
}
