package com.github.tvbox.osc.mobile.ui.detail

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.github.tvbox.osc.mobile.ui.player.DmOffIcon
import com.github.tvbox.osc.mobile.ui.player.DmOnIcon
import com.github.tvbox.osc.mobile.ui.player.PlayerHost
import com.github.tvbox.osc.mobile.ui.player.PlayerSheet
import com.github.tvbox.osc.mobile.ui.player.PlayerSession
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.ManageSearch
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Source
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.data.DetailInfo
import com.github.tvbox.osc.mobile.data.DetailUiState
import com.github.tvbox.osc.mobile.data.Episode
import com.github.tvbox.osc.mobile.data.LoadPhase
import com.github.tvbox.osc.mobile.data.PlaySource
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.ui.home.PosterCard
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import kotlinx.coroutines.launch

private val DetailBaseTabs = listOf("简介", "追更", "剧评", "推荐", "快搜")

/** 详情页：播放框和页签固定，只有页签里的内容各自滚动 */
@Composable
fun DetailScreen(
    state: DetailUiState,
    showKey: String,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onSelectSource: (Int) -> Unit,
    onSelectEpisode: (Int) -> Unit,
    onPlay: (Int) -> Unit,
    onToggleReversed: () -> Unit,
    onToggleEpisodeLayout: () -> Unit,
    onToggleSummary: () -> Unit,
    onLoadRecommend: () -> Unit,
    onQuickSearch: (String) -> Unit,
    onQuickSelectSource: (Int) -> Unit = {},
    onOpenItem: (VodItem) -> Unit,
    onOpenTmdbDetail: (Int, Boolean, com.github.tvbox.osc.mobile.ui.tmdb.TmdbVodRef?) -> Unit = { _, _, _ -> },
    onOpenPersonSheet: (Int, String?) -> Unit = { _, _ -> },
    onOpenTmdbPlot: (Int, Boolean, String) -> Unit = { _, _, _ -> },
    isFavorite: Boolean = false,
    onToggleFavorite: () -> Unit = {},
    onHistoryProgress: (Long, Long) -> Unit = { _, _ -> },
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    // 有 TMDB 匹配时在「简介」后插入「剧情」（PeekPro 详情页 Tab 结构）
    val tabs = remember(state.tmdb) {
        if (state.tmdb != null) listOf("简介", "剧情", "追更", "剧评", "推荐", "快搜")
        else DetailBaseTabs
    }
    val plotTabIndex = if (state.tmdb != null) 1 else -1
    val recommendTabIndex = tabs.indexOf("推荐")
    val quickSearchTabIndex = tabs.indexOf("快搜")
    var tab by remember(tabs) { mutableIntStateOf(0) }
    var posterOpen by remember { mutableStateOf(false) }
    var fullscreen by remember { mutableStateOf(false) }
    // 画中画：进出由播放器回调，pip 中整页只留视频
    var pip by remember { mutableStateOf(false) }
    // 播放器弹层：提升到这里，详情页 bar 的弹幕搜索按钮也能打开
    var playerSheet by remember { mutableStateOf(PlayerSheet.None) }
    // 0 跟随画面，1 强制横屏，2 强制竖屏
    var forceOrientation by remember { mutableIntStateOf(0) }

    val session = remember(context) { PlayerSession(context) }
    session.onHistoryProgress = onHistoryProgress
    LaunchedEffect(state.inlinePlay) {
        state.inlinePlay?.let { session.play(it) }
    }
    // 换剧（不同 sourceKey/id 的详情页）：立刻停掉上一部的播放与弹幕，
    // 避免新剧起播前 16:9 区域还在放旧剧
    LaunchedEffect(showKey) {
        session.stopForSwitch()
    }
    DisposableEffect(Unit) {
        onDispose { session.release() }
    }
    SideEffect {
        val episodes = state.visibleEpisodes
        val at = episodes.indexOfFirst { it.first == state.episodeIndex }
        session.updateEpisodeTitle(state.currentEpisode?.name.orEmpty())
        session.onCompleted = {
            val next = episodes.getOrNull(at + 1)
            if (next != null) onPlay(next.first)
        }
    }

    LaunchedEffect(fullscreen, forceOrientation, session.videoAspect) {
        val activity = context as? Activity ?: return@LaunchedEffect
        val window = activity.window
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (!fullscreen) {
            controller.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            forceOrientation = 0
            return@LaunchedEffect
        }
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        // 全屏方向跟画面走，也可以手动切
        val landscape = when (forceOrientation) {
            1 -> true
            2 -> false
            else -> session.videoAspect == 0f || session.videoAspect >= 1f
        }
        activity.requestedOrientation =
            if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }
    BackHandler(enabled = fullscreen) { fullscreen = false }

    LaunchedEffect(state.message) {
        if (state.message.isNotBlank()) {
            Toast.makeText(context, state.message, Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(tab, state.info?.sourceKey, state.info?.id, state.detailLoading) {
        if (state.detailLoading) return@LaunchedEffect
        when (tab) {
            recommendTabIndex -> onLoadRecommend()
            quickSearchTabIndex -> onQuickSearch(state.searchKeyword.ifBlank { state.info?.name.orEmpty() })
        }
    }

    // 状态栏高度：PeekPro 详情页外层用 0 高 AppBar 承接状态栏，视频从状态栏下方开始
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    Box(Modifier.fillMaxSize().background(scheme.background)) {
        if (!pip) {
            Column(Modifier.fillMaxSize()) {
                // 状态栏留白 + 播放器占位（16:9）
                Spacer(Modifier.fillMaxWidth().height(statusTop))
                Spacer(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                DetailTabRow(
                    tabs = tabs,
                    selected = tab,
                    onSelect = { tab = it },
                    danmakuOn = session.danmakuOn,
                    onToggleDanmaku = { session.toggleDanmaku() },
                    onDanmakuSearch = { playerSheet = PlayerSheet.DanmakuSearch },
                    isFavorite = isFavorite,
                    onToggleFavorite = onToggleFavorite,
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

                        plotTabIndex -> state.tmdb?.let { tmdb ->
                            Box(Modifier.fillMaxSize()) {
                                com.github.tvbox.osc.mobile.ui.tmdb.TmdbPlotTab(
                                    tmdbId = tmdb.tmdbId,
                                    isMovie = tmdb.isMovie,
                                    onOpenPerson = onOpenPersonSheet,
                                )
                            }
                        } ?: EmptyTab("剧情")

                        recommendTabIndex -> ItemGridTab(
                            items = state.recommend,
                            loading = state.recommendLoading,
                            emptyText = state.recommendMessage.ifBlank { "暂无推荐" },
                            onRetry = onLoadRecommend,
                            onOpenItem = onOpenItem,
                        )

                        quickSearchTabIndex -> QuickSearchTab(
                            state = state,
                            onSearch = onQuickSearch,
                            onSelectSource = onQuickSelectSource,
                            onOpenItem = onOpenItem,
                        )

                        else -> EmptyTab(tabs.getOrElse(tab) { "" })
                    }
                }
            }
            }
        }

        PlayerHost(
            session = session,
            fullscreen = fullscreen || pip,
            poster = state.tmdb?.posterPath?.takeIf { it.isNotEmpty() }
                ?.let { com.github.tvbox.osc.mobile.tmdb.TmdbApi.getImageUrl(it, "w500") }
                ?: state.info?.pic.orEmpty(),
            resolving = state.resolving,
            canPlay = state.currentSource?.episodes.orEmpty().isNotEmpty(),
            sources = state.sources,
            sourceIndex = state.sourceIndex,
            episodes = state.visibleEpisodes,
            episodeIndex = state.episodeIndex,
            episodeName = state.currentEpisode?.name.orEmpty(),
            title = state.info?.name.orEmpty(),
            meta = detailMeta(state),
            hasPrev = state.visibleEpisodes.any { it.first < state.episodeIndex },
            hasNext = state.visibleEpisodes.any { it.first > state.episodeIndex },
            onPlay = { onPlay(state.episodeIndex.coerceAtLeast(0)) },
            onBack = { if (fullscreen) fullscreen = false else onBack() },
            onPrev = {
                val prev = state.visibleEpisodes.lastOrNull { it.first < state.episodeIndex }
                if (prev != null) onPlay(prev.first)
            },
            onNext = {
                val next = state.visibleEpisodes.firstOrNull { it.first > state.episodeIndex }
                if (next != null) onPlay(next.first)
            },
            onToggleFullscreen = { fullscreen = !fullscreen },
            onToggleOrientation = {
                val portrait = context.resources.configuration.orientation ==
                    android.content.res.Configuration.ORIENTATION_PORTRAIT
                forceOrientation = if (portrait) 1 else 2
            },
            onSelectSource = onSelectSource,
            onSelectEpisode = { index -> onPlay(index) },
            onPipChanged = { pip = it },
            sheet = playerSheet,
            onOpenSheet = { playerSheet = it },
            showKey = showKey,
            tmdbLogoUrl = com.github.tvbox.osc.mobile.tmdb.TmdbApi.getImageUrl(state.tmdb?.logoPath, "original"),
            tmdbTitle = state.tmdb?.title.orEmpty(),
            tmdbCast = state.tmdbCast,
            onOpenTmdbPerson = onOpenPersonSheet,
            tmdbId = state.tmdb?.tmdbId ?: 0,
            onOpenTmdbPlot = {
                state.tmdb?.let { onOpenTmdbPlot(it.tmdbId, it.isMovie, it.title) }
            },
            modifier = if (fullscreen || pip) {
                Modifier.fillMaxSize().zIndex(2f)
            } else {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .align(Alignment.TopCenter)
                    .offset(y = statusTop)
            },
        )
    }

    if (state.summaryExpanded && !pip) {
        state.info?.let {
            // 非全屏：顶边不得高过播放器底边（状态栏 + 屏宽 16:9），
            // 再减导航栏 inset（ModalBottomSheet 会在内容下垫这一段）
            val config = LocalConfiguration.current
            val playerBottom = statusTop + config.screenWidthDp.dp * 9f / 16f
            val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            IntroDetailSheet(
                info = it,
                loading = state.detailLoading,
                onDismiss = onToggleSummary,
                maxPanelHeight = if (fullscreen) null
                else config.screenHeightDp.dp - playerBottom - navBottom,
            )
        }
    }

    if (posterOpen && !pip) {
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
                    model = rememberPicModel(
                        state.tmdb?.posterPath?.takeIf { it.isNotEmpty() }
                            ?.let { com.github.tvbox.osc.mobile.tmdb.TmdbApi.getImageUrl(it, "w780") }
                            ?: state.info?.pic.orEmpty(),
                    ),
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
    val limitGapPx = with(LocalDensity.current) { ItemTopGap.toPx() }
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
                            tmdb = state.tmdb,
                            loading = state.detailLoading,
                            onToggle = onToggleSummary,
                            onShowPoster = onShowPoster,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                        )
                    }
                }
                Column(Modifier.fillMaxWidth()) {
                    if (state.sources.isNotEmpty()) {
                        SourceSelector(
                            sources = state.sources,
                            selected = state.sourceIndex,
                            onSelect = onSelectSource,
                            modifier = Modifier
                                .padding(start = 16.dp, end = 16.dp, top = ItemTopGap)
                                .onGloballyPositioned(gate::setLimit),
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
                        modifier = Modifier
                            .padding(start = 16.dp, end = 8.dp, top = ItemTopGap)
                            .then(
                                if (state.sources.isEmpty()) {
                                    Modifier.onGloballyPositioned(gate::setLimit)
                                } else {
                                    Modifier
                                },
                            ),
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
            // 程序化滚动都只能到「播放源」贴住页签，不靠事后回拉或列表下标对齐。
            layout(constraints.maxWidth, intro.height + limitGapPx.toInt() + viewportHeightPx) {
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

/** 快搜：PeekPro _buildQuickSearchTab —— 胶囊输入框+圆形搜索按钮 / 站源 chips / 按源分组小卡网格 */
@Composable
private fun QuickSearchTab(
    state: DetailUiState,
    onSearch: (String) -> Unit,
    onSelectSource: (Int) -> Unit,
    onOpenItem: (VodItem) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var keyword by remember(state.info?.id) {
        mutableStateOf(state.quickKeyword.ifBlank { state.info?.name.orEmpty() })
    }
    Column(Modifier.fillMaxSize()) {
        // 搜索栏
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(scheme.surfaceContainerHighest.copy(alpha = 0.6f))
                    .border(1.dp, scheme.outline.copy(alpha = 0.1f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.Search,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Box(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    androidx.compose.foundation.text.BasicTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            color = scheme.onSurface,
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            if (keyword.isNotBlank()) onSearch(keyword.trim())
                        }),
                        decorationBox = { inner ->
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                                Box(Modifier.fillMaxWidth().padding(end = 24.dp)) {
                                    if (keyword.isEmpty()) {
                                        Text(
                                            "输入关键词搜索...",
                                            fontSize = 14.sp,
                                            color = scheme.onSurfaceVariant.copy(alpha = 0.5f),
                                        )
                                    }
                                    inner()
                                }
                            }
                        },
                    )
                }
                if (keyword.isNotEmpty()) {
                    Icon(
                        Icons.Rounded.Clear,
                        contentDescription = "清空",
                        tint = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { keyword = "" },
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            // 圆形搜索按钮
            Box(
                Modifier
                    .size(40.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(scheme.primary)
                    .clickable { if (keyword.isNotBlank()) onSearch(keyword.trim()) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Search,
                    contentDescription = "搜索",
                    tint = scheme.onPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        // 站源 chips 栏（搜索中左侧显示指示器；44dp 高）
        if (state.quickSearching || state.quickResults.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.quickSearching) {
                    Row(
                        Modifier.padding(start = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(
                            color = scheme.primary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "搜索中",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = scheme.primary,
                        )
                    }
                }
                androidx.compose.foundation.lazy.LazyRow(
                    Modifier.weight(1f),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(state.quickResults) { index, result ->
                        val isSelected = state.quickSelected == index
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(
                                    if (isSelected) scheme.primary
                                    else scheme.surfaceContainerHighest.copy(alpha = 0.7f),
                                )
                                .clickable { onSelectSource(index) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                result.sourceName,
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) scheme.onPrimary else scheme.onSurface,
                            )
                            Spacer(Modifier.width(6.dp))
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isSelected) scheme.onPrimary.copy(alpha = 0.2f)
                                        else scheme.primary.copy(alpha = 0.15f),
                                    )
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    "${result.items.size}",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) scheme.onPrimary else scheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
        // 结果网格（PeekPro 小卡：ratio 0.72、备注右上角徽标、28dp 文字区）
        Box(Modifier.weight(1f)) {
            val selected = state.quickResults.getOrNull(state.quickSelected)
            when {
                state.quickSearching && selected == null ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = scheme.primary, strokeWidth = 3.dp, modifier = Modifier.size(32.dp))
                    }
                selected == null ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Rounded.Search,
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(48.dp),
                            )
                            Spacer(Modifier.height(12.dp))
                            Text("暂无搜索结果", fontSize = 15.sp, color = scheme.onSurfaceVariant)
                        }
                    }
                else -> {
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
                    val columns = with(density) {
                        val available = configuration.screenWidthDp.dp.toPx() - 24.dp.toPx()
                        kotlin.math.ceil((available - 8.dp.toPx()) / (120.dp.toPx() + 8.dp.toPx()))
                            .toInt().coerceAtLeast(2)
                    }
                    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                        columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(columns),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            start = 12.dp, end = 12.dp, top = 8.dp, bottom = 100.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(selected.items.size) { index ->
                            QuickSearchCard(item = selected.items[index], onOpen = { onOpenItem(selected.items[index]) })
                        }
                    }
                }
            }
        }
    }
}

/** 快搜小卡（PeekPro T4QuickSearchCard）：封面 0.72 + 右上备注徽标 + 单行标题 */
@Composable
private fun QuickSearchCard(item: VodItem, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onOpen),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.surfaceVariant),
        ) {
            if (item.pic.isNotEmpty()) {
                coil3.compose.AsyncImage(
                    model = com.github.tvbox.osc.mobile.ui.image.rememberPicModel(item.pic),
                    contentDescription = item.name,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    Icons.Rounded.Movie,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp).align(Alignment.Center),
                )
            }
            if (item.note.isNotEmpty()) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .widthIn(max = 92.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(scheme.primary.copy(alpha = 0.92f))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text(
                        stripHtmlTag(item.note),
                        color = scheme.onPrimary,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(30.dp)
                .padding(start = 6.dp, top = 6.dp, end = 6.dp, bottom = 2.dp),
        ) {
            Text(
                stripHtmlTag(item.name),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
}

private fun stripHtmlTag(text: String): String = text.replace(Regex("<[^>]*>"), "")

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

@Composable
private fun DetailTabRow(
    tabs: List<String>,
    modifier: Modifier = Modifier,
    selected: Int,
    onSelect: (Int) -> Unit,
    danmakuOn: Boolean,
    onToggleDanmaku: () -> Unit,
    onDanmakuSearch: () -> Unit,
    isFavorite: Boolean = false,
    onToggleFavorite: () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(scheme.background)
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            items(tabs.size) { index ->
                val isSelected = index == selected
                Column(
                    Modifier
                        .testTag("detailTab$index")
                        .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelect(index) }),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // PeekPro：文字在 36dp 行内居中，指示条贴 bar 底部（距底 4dp）
                    Box(Modifier.height(36.dp), contentAlignment = Alignment.Center) {
                        // 两状态同字重：这台设备粗体 CJK 字形的垂直度量与常规体不同，
                        // 行高裁剪也压不平，唯有同字重才能保证基线一致；选中靠颜色+指示条区分
                        Text(
                            text = tabs[index],
                            fontSize = 13.sp,
                            maxLines = 1,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isSelected) scheme.onSurface else scheme.onSurfaceVariant,
                        )
                    }
                    Box(
                        Modifier
                            .padding(bottom = 4.dp)
                            .width(18.dp)
                            .height(2.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (isSelected) scheme.primary else Color.Transparent),
                    )
                }
            }
        }
        // PeekPro 详情页 bar：弹幕搜索在左，弹幕开关在右（dm_on/dm_off 字体图标）。
        // 图标中心对齐页签文字中心（36dp 行），而不是整个 44dp bar
        Box(Modifier.height(36.dp)) {
            Row(
                Modifier.fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDanmakuSearch, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Rounded.ManageSearch,
                        contentDescription = "弹幕搜索",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
                IconButton(onClick = onToggleDanmaku, modifier = Modifier.size(36.dp)) {
                    if (danmakuOn) {
                        DmOnIcon(iconSize = 22.dp, tint = scheme.primary, label = "关闭弹幕")
                    } else {
                        DmOffIcon(iconSize = 22.dp, tint = scheme.onSurfaceVariant, label = "开启弹幕")
                    }
                }
                // PeekPro：弹幕开关右侧是收藏星标，已收藏时用 error 色
                IconButton(onClick = onToggleFavorite, modifier = Modifier.size(36.dp)) {
                    Icon(
                        if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = if (isFavorite) "取消收藏" else "收藏",
                        tint = if (isFavorite) scheme.error else scheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun IntroCard(
    info: DetailInfo,
    tmdb: com.github.tvbox.osc.mobile.data.DetailTmdbInfo?,
    loading: Boolean,
    onToggle: () -> Unit,
    onShowPoster: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    // TMDB 匹配时：海报/简介/年份优先用 TMDB（PeekPro applyRuntimeTmdbMetadata）
    val posterUrl = tmdb?.posterPath
        ?.takeIf { it.isNotEmpty() }
        ?.let { com.github.tvbox.osc.mobile.tmdb.TmdbApi.getImageUrl(it, "w500") }
        ?.ifEmpty { null }
        ?: info.pic.ifEmpty { null }
    val summary = remember(info, tmdb) { summaryLines(info, tmdb) }
    Box(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(scheme.surfaceContainerHighest.copy(alpha = 0.9f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.28f), shape),
    ) {
        if (posterUrl != null) {
            AsyncImage(
                model = rememberPicModel(posterUrl),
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
                if (posterUrl != null) {
                    AsyncImage(
                        model = rememberPicModel(posterUrl),
                        contentDescription = info.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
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

/** T4IntroDetailPanel：默认 70% 屏高，详情正文独立滚动，不改变外层限位。
 *  非全屏时传入 maxPanelHeight 压到播放器底边以下。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IntroDetailSheet(
    info: DetailInfo,
    loading: Boolean,
    onDismiss: () -> Unit,
    maxPanelHeight: Dp? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val screenH = LocalConfiguration.current.screenHeightDp.dp
    val panelH = if (maxPanelHeight != null) minOf(screenH * 0.7f, maxPanelHeight) else screenH * 0.7f
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        containerColor = scheme.surface,
    ) {
        Column(Modifier.fillMaxWidth().height(panelH).testTag("detailIntroSheet")) {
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
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        .padding(horizontal = 12.dp, vertical = 6.dp),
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
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("合集", fontSize = 14.sp, color = scheme.onSurface)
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
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) scheme.primary else scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/** 头部简介：TMDB 优先（类型 · 年份 / 简介 / 演员 / 导演），否则用接口数据 */
private fun summaryLines(info: DetailInfo, tmdb: com.github.tvbox.osc.mobile.data.DetailTmdbInfo?): List<String> {
    val lines = ArrayList<String>(5)
    if (tmdb != null) {
        val head = listOfNotNull(
            tmdb.genres?.takeIf { it.isNotBlank() },
            tmdb.year?.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
        if (head.isNotEmpty()) lines += head
        if (tmdb.rating != null && tmdb.rating > 0) lines += "TMDB 评分：%.1f".format(tmdb.rating)
        if (!tmdb.overview.isNullOrBlank()) {
            lines += "简介：${tmdb.overview.trim()}"
        } else {
            lines += "简介：${stripHtml(info.content).ifBlank { "暂无简介" }}"
        }
        return lines
    }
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

/** 播放器底部影片卡第二行：备注 / 导演 / 演员 */
private fun detailMeta(state: DetailUiState): String {
    val info = state.info ?: return ""
    return listOfNotNull(
        info.remarks.takeIf { it.isNotBlank() }?.let { "备注 $it" },
        info.director.takeIf { it.isNotBlank() }?.let { "导演 $it" },
        info.actor.takeIf { it.isNotBlank() }?.let { "演员 $it" },
    ).joinToString("  /  ")
}
