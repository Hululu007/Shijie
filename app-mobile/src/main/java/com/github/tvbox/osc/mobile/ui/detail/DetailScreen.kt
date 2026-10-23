package com.github.tvbox.osc.mobile.ui.detail

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Source
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.data.DetailInfo
import com.github.tvbox.osc.mobile.data.DetailUiState
import com.github.tvbox.osc.mobile.data.Episode
import com.github.tvbox.osc.mobile.data.LoadPhase
import com.github.tvbox.osc.mobile.data.PlayRequest
import com.github.tvbox.osc.mobile.data.PlaySource
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.ui.home.PosterCard
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.player.MyVideoView
import com.github.tvbox.osc.util.PlayerHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

private val DetailTabs = listOf("简介", "追更", "剧评", "推荐", "快搜")

/** 详情页：播放框和页签固定，只有页签里的内容各自滚动 */
@Composable
fun DetailScreen(
    state: DetailUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onSelectSource: (Int) -> Unit,
    onSelectEpisode: (Int) -> Unit,
    onPlay: (Int) -> Unit,
    onToggleReversed: () -> Unit,
    onToggleEpisodeLayout: () -> Unit,
    onToggleSummary: () -> Unit,
    onFullscreen: () -> Unit,
    onLoadRecommend: () -> Unit,
    onQuickSearch: (String) -> Unit,
    onOpenItem: (VodItem) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var posterOpen by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        if (state.message.isNotBlank()) {
            Toast.makeText(context, state.message, Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(tab, state.info?.sourceKey, state.info?.id, state.detailLoading) {
        if (state.detailLoading) return@LaunchedEffect
        when (tab) {
            3 -> onLoadRecommend()
            4 -> onQuickSearch(state.searchKeyword.ifBlank { state.info?.name.orEmpty() })
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(scheme.background),
    ) {
        InlinePlayer(
            poster = state.info?.pic.orEmpty(),
            play = state.inlinePlay,
            resolving = state.resolving,
            canPlay = state.currentSource?.episodes.orEmpty().isNotEmpty(),
            active = state.fullscreenPlay == null,
            onPlay = { onPlay(state.episodeIndex.coerceAtLeast(0)) },
            onFullscreen = onFullscreen,
            onBack = onBack,
        )
        DetailTabRow(
            selected = tab,
            onSelect = { tab = it },
            onStar = { Toast.makeText(context, "收藏还没做", Toast.LENGTH_SHORT).show() },
            onDanmaku = { Toast.makeText(context, "弹幕还没做", Toast.LENGTH_SHORT).show() },
        )

        Box(Modifier.weight(1f)) {
        when (state.phase) {
            LoadPhase.Loading -> Box(Modifier.fillMaxSize())

            LoadPhase.Error -> Column(
                Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(state.message.ifBlank { "加载失败" }, color = scheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = onRetry) { Text("重试") }
            }

            else -> when (tab) {
                0 -> IntroTab(
                    state = state,
                    onSelectSource = onSelectSource,
                    onSelectEpisode = onSelectEpisode,
                    onPlay = onPlay,
                    onToggleReversed = onToggleReversed,
                    onToggleEpisodeLayout = onToggleEpisodeLayout,
                    onToggleSummary = onToggleSummary,
                    onShowPoster = { posterOpen = true },
                )

                3 -> ItemGridTab(
                    items = state.recommend,
                    loading = state.recommendLoading,
                    emptyText = state.recommendMessage.ifBlank { "暂无推荐" },
                    onRetry = onLoadRecommend,
                    onOpenItem = onOpenItem,
                )

                4 -> QuickSearchTab(
                    state = state,
                    onSearch = onQuickSearch,
                    onOpenItem = onOpenItem,
                )

                else -> EmptyTab(DetailTabs[tab])
            }
        }
        }
    }

    if (state.summaryExpanded) {
        state.info?.let { IntroDetailSheet(it, state.detailLoading, onToggleSummary) }
    }

    if (posterOpen) {
        Dialog(
            onDismissRequest = { posterOpen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable { posterOpen = false },
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = rememberPicModel(state.info?.pic.orEmpty()),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun IntroTab(
    state: DetailUiState,
    onSelectSource: (Int) -> Unit,
    onSelectEpisode: (Int) -> Unit,
    onPlay: (Int) -> Unit,
    onToggleReversed: () -> Unit,
    onToggleEpisodeLayout: () -> Unit,
    onToggleSummary: () -> Unit,
    onShowPoster: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val pageState = rememberScrollState()
    val episodeState = rememberLazyGridState()
    val gate = remember(pageState) { DetailScrollGate(pageState) }
    val inlineHeight = inlineEpisodeHeight()
    val episodes = state.visibleEpisodes
    BoxWithConstraints(Modifier.fillMaxSize().testTag("detailIntroViewport")) {
        val viewportHeightPx = constraints.maxHeight
        // 只把简介高度计入外层的可滚动范围。播放源、合集头和选集视口
        // 在同一个内容面板里移动，但选集的高度/末行补白不增加外层范围。
        Layout(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(pageState, overscrollEffect = null)
                .onGloballyPositioned(gate::setContent),
            content = {
                Box(Modifier.fillMaxWidth()) {
                    state.info?.let { info ->
                        IntroCard(
                            info = info,
                            loading = state.detailLoading,
                            onToggle = onToggleSummary,
                            onShowPoster = onShowPoster,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                        )
                    }
                }
                Column(Modifier.fillMaxWidth().onGloballyPositioned(gate::setLimit)) {
                    if (state.sources.isNotEmpty()) {
                        SourceSelector(
                            sources = state.sources,
                            selected = state.sourceIndex,
                            onSelect = onSelectSource,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = ItemTopGap),
                        )
                    }
                    EpisodeHeader(
                        current = state.currentEpisode,
                        reversed = state.reversed,
                        grid = state.episodeGrid,
                        resolving = state.resolving,
                        onToggleReversed = onToggleReversed,
                        onToggleLayout = onToggleEpisodeLayout,
                        onLocate = {
                            val target = episodes.indexOfFirst { it.first == state.episodeIndex }
                            if (target >= 0) scope.launch { episodeState.animateScrollToItem(target) }
                        },
                        onPlayCurrent = { onPlay(state.episodeIndex) },
                        modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = ItemTopGap),
                    )
                    // 合集下面这块单独滚，最后一行能滚到第一行的位置
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(inlineHeight)
                            .nestedScroll(gate.episodeConnection),
                    ) {
                        if (episodes.isNotEmpty()) {
                            LazyVerticalGrid(
                                state = episodeState,
                                columns = GridCells.Fixed(if (state.episodeGrid) 4 else 1),
                                modifier = Modifier.fillMaxSize().testTag("detailEpisodeViewport"),
                                overscrollEffect = null,
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 8.dp,
                                    bottom = (inlineHeight - EpisodeCellHeight - 8.dp).coerceAtLeast(0.dp),
                                ),
                                horizontalArrangement = Arrangement.spacedBy(EpisodeSpacing),
                                verticalArrangement = Arrangement.spacedBy(EpisodeSpacing),
                            ) {
                                items(episodes, key = { (index, _) -> index }) { (index, episode) ->
                                    EpisodeCell(
                                        episode = episode,
                                        index = index,
                                        selected = index == state.episodeIndex,
                                        onClick = { onPlay(index) },
                                    )
                                }
                            }
                        } else {
                            Box(Modifier.fillMaxSize().padding(16.dp)) {
                                Text(
                                    text = if (state.sources.isEmpty()) "" else "当前线路暂无剧集",
                                    fontSize = 13.sp,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
        ) { measurables, constraints ->
            val childConstraints = constraints.copy(minHeight = 0)
            val intro = measurables[0].measure(childConstraints)
            val panel = measurables[1].measure(childConstraints)
            // verticalScroll 的 maxValue 从测量结果得到，拖动、fling、
            // 程序化滚动都只能到 panel 顶边，不靠事后回拉或列表下标对齐。
            layout(constraints.maxWidth, intro.height + viewportHeightPx) {
                intro.placeRelative(0, 0)
                panel.placeRelative(0, intro.height)
            }
        }
    }
}

@Composable
private fun ItemGridTab(
    items: List<VodItem>,
    loading: Boolean,
    emptyText: String,
    onOpenItem: (VodItem) -> Unit,
    onRetry: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    if (loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                color = scheme.primary,
                strokeWidth = 2.dp,
                modifier = Modifier.size(26.dp),
            )
        }
        return
    }
    if (items.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = emptyText,
                fontSize = 13.sp,
                color = scheme.onSurfaceVariant,
            )
            TextButton(onClick = onRetry) { Text("重试") }
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(items.size) { index ->
            val item = items[index]
            PosterCard(item = item, onClick = { onOpenItem(item) }, onLongClick = {})
        }
    }
}

@Composable
private fun QuickSearchTab(
    state: DetailUiState,
    onSearch: (String) -> Unit,
    onOpenItem: (VodItem) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var keyword by remember(state.info?.id) {
        mutableStateOf(state.searchKeyword.ifBlank { state.info?.name.orEmpty() })
    }
    Column(Modifier.fillMaxSize()) {
        TextField(
            value = keyword,
            onValueChange = { keyword = it },
            singleLine = true,
            placeholder = { Text("输入片名搜索", fontSize = 14.sp) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch(keyword) }),
            shape = RoundedCornerShape(14.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = scheme.surfaceContainerHighest,
                unfocusedContainerColor = scheme.surfaceContainerHighest,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp),
        )
        Box(Modifier.weight(1f)) {
            ItemGridTab(
                items = state.searchResults,
                loading = state.searchLoading,
                emptyText = state.searchMessage.ifBlank { "没有搜到结果" },
                onRetry = { onSearch(keyword) },
                onOpenItem = onOpenItem,
            )
        }
    }
}

@Composable
private fun EmptyTab(title: String) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Text(
            text = "「$title」还没有接入",
            fontSize = 13.sp,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 40.dp),
        )
    }
}

/** 顶部 16:9 播放框：没播时是剧照 + 播放键，播起来就在框里放 */
@Composable
private fun InlinePlayer(
    poster: String,
    play: PlayRequest?,
    resolving: Boolean,
    canPlay: Boolean,
    active: Boolean,
    onPlay: () -> Unit,
    onFullscreen: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var controlsVisible by remember { mutableStateOf(true) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableFloatStateOf(-1f) }

    val videoView = remember(play?.url) {
        if (play == null) {
            null
        } else {
            MyVideoView(context).apply {
                PlayerHelper.updateCfg(this, JSONObject())
                keepScreenOn = true
                setUrl(play.url, play.headers)
                start()
            }
        }
    }

    DisposableEffect(videoView) {
        onDispose { videoView?.release() }
    }

    LaunchedEffect(playing, controlsVisible) {
        if (playing && controlsVisible) {
            delay(4000)
            controlsVisible = false
        }
    }

    LaunchedEffect(videoView, active) {
        if (videoView == null) return@LaunchedEffect
        if (!active) {
            videoView.pause()
            playing = false
            return@LaunchedEffect
        }
        playing = true
        videoView.start()
        while (true) {
            duration = videoView.duration.coerceAtLeast(0L)
            position = videoView.currentPosition.coerceAtLeast(0L)
            playing = videoView.isPlaying
            delay(500)
        }
    }

    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .background(Color.Black),
    ) {
        if (videoView != null) {
            AndroidView(factory = { videoView }, modifier = Modifier.fillMaxSize())
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable { controlsVisible = !controlsVisible },
            )
            if (controlsVisible) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.4f))
                        .clickable {
                            if (playing) videoView.pause() else videoView.start()
                            playing = !playing
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(30.dp),
                    )
                }
                Row(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.55f),
                            ),
                        )
                        .padding(start = 12.dp, end = 4.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatTime(if (dragging >= 0f) dragging.toLong() else position),
                        color = Color.White,
                        fontSize = 11.sp,
                    )
                    Slider(
                        value = if (dragging >= 0f) dragging else position.toFloat(),
                        onValueChange = { dragging = it },
                        onValueChangeFinished = {
                            if (dragging >= 0f) {
                                videoView.seekTo(dragging.toLong())
                                position = dragging.toLong()
                                dragging = -1f
                            }
                        },
                        valueRange = 0f..(duration.coerceAtLeast(1L)).toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color.White.copy(alpha = 0.35f),
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp)
                            .height(28.dp),
                    )
                    Text(
                        text = formatTime(duration),
                        color = Color.White,
                        fontSize = 11.sp,
                    )
                    IconButton(onClick = onFullscreen) {
                        Icon(
                            Icons.Rounded.Fullscreen,
                            contentDescription = "全屏",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        } else {
            if (poster.isNotBlank()) {
                AsyncImage(
                    model = rememberPicModel(poster),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            } else {
                Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.surfaceVariant))
            }
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.25f),
                            1f to Color.Black.copy(alpha = 0.45f),
                        ),
                    ),
            )
            if (resolving) {
                CircularProgressIndicator(
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center).size(32.dp),
                )
            } else {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = if (canPlay) 0.94f else 0.5f))
                        .clickable(enabled = canPlay, onClick = onPlay),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = "播放",
                        tint = Color(0xFF16161C),
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
        }

        IconButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(4.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.28f)),
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = Color.White,
            )
        }
    }
}

private fun formatTime(ms: Long): String {
    if (ms <= 0) return "00:00"
    val totalSeconds = (ms / 1000).toInt()
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%02d:%02d".format(minutes, seconds)
}

/** 简介 / 追更 / 剧评 / 推荐 / 快搜 + 右侧收藏、弹幕 */
@Composable
private fun DetailTabRow(
    modifier: Modifier = Modifier,
    selected: Int,
    onSelect: (Int) -> Unit,
    onStar: () -> Unit,
    onDanmaku: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .background(scheme.background)
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            items(DetailTabs.size) { index ->
                val isSelected = index == selected
                Column(
                    Modifier
                        .testTag("detailTab$index")
                        .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelect(index) })
                        .padding(top = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Layout(content = {
                        Text(
                            text = DetailTabs[index],
                            fontSize = if (isSelected) 17.sp else 15.sp,
                            lineHeight = 22.sp,
                            maxLines = 1,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) scheme.onSurface else scheme.onSurfaceVariant,
                        )
                    }) { measurables, constraints ->
                        val text = measurables.single().measure(constraints.copy(minHeight = 0))
                        // 所有字号共用同一条基线；文字变大只向上长，指示条位置固定。
                        val baseline = 19.sp.roundToPx()
                        layout(text.width, 24.sp.roundToPx(), mapOf(FirstBaseline to baseline)) {
                            text.placeRelative(0, baseline - text[FirstBaseline])
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier
                            .width(18.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (isSelected) scheme.primary else Color.Transparent),
                    )
                }
            }
        }
        IconButton(onClick = onDanmaku) {
            Icon(
                Icons.Rounded.Subtitles,
                contentDescription = "弹幕",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        IconButton(onClick = onStar) {
            Icon(
                Icons.Rounded.Star,
                contentDescription = "收藏",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(21.dp),
            )
        }
    }
}

@Composable
private fun IntroCard(
    info: DetailInfo,
    loading: Boolean,
    onToggle: () -> Unit,
    onShowPoster: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    val summary = remember(info) { summaryLines(info) }
    Box(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(scheme.surfaceContainerHighest.copy(alpha = 0.9f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.28f), shape),
    ) {
        if (info.pic.isNotBlank()) {
            AsyncImage(
                model = rememberPicModel(info.pic),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .alpha(0.24f),
            )
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                scheme.surface.copy(alpha = 0.94f),
                                scheme.surface.copy(alpha = 0.72f),
                                scheme.surface.copy(alpha = 0.34f),
                            ),
                            endX = 900f,
                        ),
                    ),
            )
        }
        Row(Modifier.padding(14.dp)) {
            Box(
                Modifier
                    .size(width = 115.dp, height = 153.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(scheme.surfaceVariant)
                    .clickable(onClick = onShowPoster),
            ) {
                AsyncImage(
                    model = rememberPicModel(info.pic),
                    contentDescription = info.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(
                Modifier
                    .weight(1f)
                    .height(153.dp)
                    .testTag("detailIntroInfo")
                    .clickable(onClick = onToggle),
            ) {
                Text(
                    text = info.name,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                if (info.sourceName.isNotBlank()) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(scheme.primaryContainer.copy(alpha = 0.5f))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.Source,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = info.sourceName,
                            fontSize = 13.sp,
                            color = scheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                if (loading) {
                    listOf(1f, 1f, 0.62f).forEachIndexed { index, fraction ->
                        Box(
                            Modifier
                                .padding(top = if (index == 0) 2.dp else 9.dp)
                                .fillMaxWidth(fraction)
                                .height(11.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(scheme.onSurfaceVariant.copy(alpha = 0.12f)),
                        )
                    }
                } else {
                    Text(
                        text = summary.joinToString("\n"),
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        color = scheme.outline,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** T4IntroDetailPanel：70% 屏高，详情正文独立滚动，不改变外层限位。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IntroDetailSheet(info: DetailInfo, loading: Boolean, onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        containerColor = scheme.surface,
    ) {
        Column(Modifier.fillMaxWidth().height((LocalConfiguration.current.screenHeightDp * 0.7f).dp).testTag("detailIntroSheet")) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("详情", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, contentDescription = "关闭详情") }
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState())
                    .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 100.dp),
            ) {
                Text(info.name, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Text(
                    listOf(info.type, info.area, info.year.takeIf { it > 0 }?.toString().orEmpty())
                        .filter { it.isNotBlank() }.joinToString(" · "),
                    fontSize = 12.sp, color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                val sections = listOf(
                    "备注" to info.remarks,
                    "演职人员" to info.actor,
                    "导演" to info.director,
                    "简介" to if (loading) "正在加载简介…" else stripHtml(info.content).ifBlank { "暂无简介" },
                )
                sections.filter { it.second.isNotBlank() }.forEach { (title, content) ->
                    Text("$title：", fontSize = 16.sp, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
                    Text(stripHtml(content), fontSize = 14.sp, lineHeight = 21.sp, color = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun SourceSelector(
    sources: List<PlaySource>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier) {
        Text(
            text = "播放源",
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(10.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(sources.size) { index ->
                val source = sources[index]
                val isSelected = index == selected
                Row(
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (isSelected) scheme.primaryContainer else Color.Transparent)
                        .border(
                            width = 1.2.dp,
                            color = if (isSelected) scheme.primary
                            else scheme.outlineVariant.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(16.dp),
                        )
                        .clickable { onSelect(index) }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = source.flag.ifBlank { "线路${index + 1}" },
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isSelected) scheme.primary else scheme.onSurfaceVariant,
                    )
                    if (source.episodes.isEmpty()) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = scheme.error.copy(alpha = 0.7f),
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }
    }
}

/** 选集格高度 */
private val EpisodeCellHeight = 44.dp

/** 选集格间距 */
private val EpisodeSpacing = 6.dp

/** 每行标题距上一块的留白 */
private val ItemTopGap = 16.dp

/** 合集视口高度：420 起，最多 560，屏高 55% */
@Composable
private fun inlineEpisodeHeight(): Dp {
    val screen = LocalConfiguration.current.screenHeightDp.dp
    return maxOf(420.dp, minOf(560.dp, screen * 0.55f))
}

/**
 * 详情页的滚动分工：外层最多滚到「播放源」贴住页签，
 * 合集下面那块是独立视口，它滚到顶再往下拉，位移还给外层。
 */
private class DetailScrollGate(
    private val pageState: ScrollState,
) {
    private var content: LayoutCoordinates? = null
    private var limit: LayoutCoordinates? = null

    fun setContent(coordinates: LayoutCoordinates) {
        content = coordinates
    }

    fun setLimit(coordinates: LayoutCoordinates) {
        limit = coordinates
    }

    /** 播放源块在内容中的真实偏移 - 当前外层滚动偏移。 */
    private fun remainPx(): Float {
        val content = content
        val limit = limit
        val sourceTop = if (content?.isAttached == true && limit?.isAttached == true) {
            content.localPositionOf(limit, Offset.Zero).y
        } else {
            pageState.maxValue.toFloat()
        }
        return (sourceTop - pageState.value).coerceAtLeast(0f)
    }

    val episodeConnection = object : NestedScrollConnection {
        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource,
        ): Offset {
            // 先让选集消费。只有到顶后的下拉余量才交给外层；向上到末行
            // 的余量在这里截断，不能被父 scrollable 拿去继续收起简介。
            if (available.y > 0f) scrollOuter(-available.y)
            return Offset(0f, available.y)
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
            Velocity(0f, available.y)
    }

    private fun scrollOuter(delta: Float): Float {
        // dispatchRawDelta 会绕过 nested scroll，因此这里仍然先裁剪。
        val allowed = delta.coerceIn(-pageState.value.toFloat(), remainPx())
        return pageState.dispatchRawDelta(allowed)
    }
}

@Composable
private fun EpisodeHeader(
    current: Episode?,
    reversed: Boolean,
    grid: Boolean,
    resolving: Boolean,
    onToggleReversed: () -> Unit,
    onToggleLayout: () -> Unit,
    onLocate: () -> Unit,
    onPlayCurrent: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("合集", fontSize = 15.sp, color = scheme.onSurface)
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (current != null) "正在播放：${current.name}" else "请选择集数",
            fontSize = 12.sp,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (resolving) {
            CircularProgressIndicator(
                color = scheme.primary,
                strokeWidth = 2.dp,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
        } else if (current != null) {
            IconButton(onClick = onPlayCurrent) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = "播放当前集",
                    tint = scheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        IconButton(onClick = onToggleLayout) {
            Icon(
                imageVector = if (grid) Icons.Rounded.GridView else Icons.Rounded.ViewAgenda,
                contentDescription = if (grid) "切换为列表" else "切换为网格",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp),
            )
        }
        IconButton(onClick = onLocate) {
            Icon(
                Icons.Rounded.MyLocation,
                contentDescription = "定位当前集",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp),
            )
        }
        IconButton(onClick = onToggleReversed) {
            Icon(
                imageVector = if (reversed) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                contentDescription = if (reversed) "切换为正序" else "切换为倒序",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EpisodeCell(
    episode: Episode,
    index: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .height(EpisodeCellHeight)
            .clip(shape)
            .background(
                if (selected) scheme.primaryContainer else scheme.surfaceContainerHighest.copy(alpha = 0.45f),
            )
            .then(
                if (selected) {
                    Modifier.border(1.2.dp, scheme.primary, shape)
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = episode.name.ifBlank { "第${index + 1}集" },
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) scheme.primary else scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/** 头部简介：类型 · 地区 · 年份 / 备注 / 演员 / 导演 / 简介 */
private fun summaryLines(info: DetailInfo): List<String> {
    val lines = ArrayList<String>(5)
    val head = listOfNotNull(
        info.type.takeIf { it.isNotBlank() },
        info.area.takeIf { it.isNotBlank() },
        info.year.takeIf { it > 0 }?.toString(),
    ).joinToString(" · ")
    if (head.isNotEmpty()) lines += head
    if (info.remarks.isNotBlank()) lines += "备注：${info.remarks}"
    if (info.actor.isNotBlank()) lines += "演员：${info.actor}"
    if (info.director.isNotBlank()) lines += "导演：${info.director}"
    lines += "简介：${stripHtml(info.content).ifBlank { "暂无简介" }}"
    return lines
}

/** 接口里的简介常带 HTML，简单压成纯文本 */
private fun stripHtml(raw: String): String {
    if (raw.isBlank()) return ""
    var text = raw
    repeat(2) { text = text.replace("&amp;", "&") }
    return text
        .replace(Regex("(?i)<br\\s*/?>"), "\n")
        .replace(Regex("(?i)</p>"), "\n")
        .replace(Regex("<[^>]+>"), "")
        .replace(Regex("&#[0-9]+;"), "")
        .replace("&nbsp;", " ")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace(Regex("[ \\t]{2,}"), " ")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()
}
