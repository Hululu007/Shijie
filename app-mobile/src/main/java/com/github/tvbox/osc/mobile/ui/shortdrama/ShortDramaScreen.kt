package com.github.tvbox.osc.mobile.ui.shortdrama

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.data.action.MobileActionHandler
import com.github.tvbox.osc.mobile.data.shortdrama.*
import com.github.tvbox.osc.mobile.node.NodeUiEvents
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

internal val DramaOrange = Color(0xFFFF6D3A)
internal val DramaAccent: Color
    @Composable get() = if (MaterialTheme.colorScheme.surface.luminance() < .5f) Color(0xFFFF8A65) else DramaOrange
internal val DramaBackground: Color
    @Composable get() = if (MaterialTheme.colorScheme.surface.luminance() < .5f) Color(0xFF121212) else Color(0xFFFAF8F5)

private data class DramaPlayerRoute(val detail: DramaDetail, val episode: Int, val source: Int)

/** PeekPro's short-drama tab is an independent shell with its own five-item bottom bar. */
@Composable
fun ShortDramaScreen(active: Boolean, onExit: () -> Unit, onOpenApi: () -> Unit) {
    val vm: ShortDramaHomeViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val sourceRevision by ShortDramaRepository.sourceRevision.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val playbackPool = remember { DramaPlaybackPool() }
    var sourcesOpen by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchInitial by remember { mutableStateOf("") }
    var searchSource by remember { mutableStateOf("") }
    var folders by remember { mutableStateOf<List<DramaItem>>(emptyList()) }
    var player by remember { mutableStateOf<DramaPlayerRoute?>(null) }
    var details by remember { mutableStateOf<DramaDetail?>(null) }
    var comments by remember { mutableStateOf<Pair<DramaDetail, DramaEpisode>?>(null) }
    var opening by remember { mutableStateOf<DramaItem?>(null) }
    var openJob by remember { mutableStateOf<Job?>(null) }
    var openingGeneration by remember { mutableIntStateOf(0) }
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomPadding = if (navInset < 8.dp) 20.dp else navInset
    val bottomInset = bottomPadding + 52.dp
    val overlay = searchOpen || folders.isNotEmpty() || player != null || details != null || comments != null || opening != null
    val immersive = state.tab == 0 || player != null
    val feedActive = active && resumed && state.tab == 0 && !overlay && !sourcesOpen

    if (active) SystemBarIconClaim(immersive || MaterialTheme.colorScheme.surface.luminance() < .5f)
    LaunchedEffect(active, sourceRevision) { if (active) vm.syncSources() }
    LaunchedEffect(feedActive) { vm.setFeedActive(feedActive) }
    LaunchedEffect(Unit) { NodeUiEvents.sitesMerged.collect { vm.syncSources(force = true) } }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ -> resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    DisposableEffect(Unit) { onDispose { openJob?.cancel(); playbackPool.clear(); vm.setFeedActive(false) } }

    fun openPlayer(detail: DramaDetail, episode: Int = 0, source: Int = 0) {
        details = null
        comments = null
        player = DramaPlayerRoute(detail, episode, source)
    }

    fun openItem(item: DramaItem, resume: Boolean = false) {
        if (item.isFolder) {
            folders = folders + item
            return
        }
        val source = ApiConfig.get().getSource(item.sourceKey)
        if (item.action.isNotEmpty() || item.tag == "action") {
            if (source == null) return
            MobileActionHandler.handle(
                item = VodItem(item.id, item.name, item.pic, item.remarks, item.year.toIntOrNull() ?: 0,
                    item.type, "", item.sourceKey, item.tag, item.year, item.action.ifBlank { null }),
                source = source,
                onRefresh = { vm.loadCategory() },
                onOpenWebview = { url, _ -> NodeUiEvents.emitWebview(url) },
                onNavigateDetail = { id, name -> openItem(item.copy(id = id, name = name ?: item.name, action = "", tag = "")) },
                onNavigateSearch = { keyword, _ -> searchInitial = keyword; searchSource = item.sourceKey; searchOpen = true },
            )
            return
        }
        if (opening != null) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val request = ++openingGeneration
        opening = item
        openJob = scope.launch {
            try {
                val detail = ShortDramaRepository.detail(item)
                if (request != openingGeneration) return@launch
                if (detail.sources.none { it.episodes.isNotEmpty() }) error("暂无可播放的剧集")
                val progress = if (resume) ShortDramaRepository.progress(item.sourceKey, item.id) else null
                openPlayer(detail, progress?.episodeIndex ?: 0, progress?.sourceIndex ?: 0)
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                if (request == openingGeneration) Toast.makeText(context, "加载失败：${error.message.orEmpty()}", Toast.LENGTH_SHORT).show()
            } finally {
                if (request == openingGeneration) opening = null
            }
        }
    }

    BackHandler(enabled = active && !overlay) {
        if (state.tab == 1 && vm.backFolder()) return@BackHandler
        onExit()
    }

    CompositionLocalProvider(LocalDramaPlaybackPool provides playbackPool) {
    Box(Modifier.fillMaxSize().background(if (state.tab == 0) Color.Black else DramaBackground)) {
        KeepAliveDramaTab(visible = state.tab == 0) {
            DramaFeed(
                state = state, active = feedActive, bottomInset = bottomInset,
                onIndex = vm::setFeedIndex, onRefresh = vm::refreshFeed,
                onRetryDetail = vm::retryFeedDetail, onFailure = vm::failFeed, onPlayed = vm::feedPlayed,
                onOpenPlayer = { detail, episode -> openPlayer(detail, episode) }, onOpenApi = onOpenApi,
            )
        }
        KeepAliveDramaTab(visible = state.tab == 1) {
            DramaTheater(
                state = state, bottomInset = bottomInset, onRetry = vm::loadTheater,
                onRefresh = { vm.loadCategory() }, onLoadMore = { vm.loadCategory(more = true) },
                onSelectCategory = vm::selectCategory, onMoveCategory = vm::moveCategory,
                onSelectFilter = vm::selectFilter, onBackFolder = { vm.backFolder() },
                onItem = { if (it.isFolder) vm.enterFolder(it) else openItem(it) },
                onSearch = { searchInitial = ""; searchSource = state.sourceKey; searchOpen = true },
                onOpenApi = onOpenApi,
            )
        }
        KeepAliveDramaTab(visible = state.tab == 2) {
            DramaHistory(bottomInset, onItem = { item, resume -> openItem(item, resume) })
        }
        DramaBottomBar(state.tab, bottomPadding, onSelect = vm::selectTab,
            onSources = { sourcesOpen = true }, onExit = onExit, modifier = Modifier.align(Alignment.BottomCenter))

        if (searchOpen) DramaSearchScreen(
            sourceKey = searchSource, initial = searchInitial, onBack = { searchOpen = false }, onItem = { openItem(it) },
        )
        if (folders.isNotEmpty()) {
            val folder = folders.last()
            key(folder.key) {
                DramaFolderScreen(folder, onBack = { folders = folders.dropLast(1) }, onItem = { openItem(it) })
            }
        }
        player?.let { route ->
            key(route.detail.item.key, route.episode, route.source) {
                ShortDramaPlayer(
                    detail = route.detail, initialEpisode = route.episode, initialSource = route.source,
                    active = active && details == null && opening == null,
                    prepare = active,
                    onBack = { player = null },
                    onDetails = { details = it },
                    onComments = { detail, episode -> comments = detail to episode },
                )
            }
        }
        details?.let { detail ->
            ShortDramaDetailScreen(detail, onBack = { details = null }, onPlay = { item ->
                if (item.key == player?.detail?.item?.key) details = null else openItem(item)
            })
        }
        comments?.let { (detail, episode) ->
            ShortDramaCommentSheet(detail, episode, onDismiss = { comments = null })
        }
        if (opening != null) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .32f)).clickable(enabled = false) {}, contentAlignment = Alignment.Center) {
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(Modifier.size(28.dp), color = DramaAccent, strokeWidth = 2.5.dp)
                        Spacer(Modifier.height(14.dp))
                        Text("加载中...", fontSize = 14.sp)
                    }
                }
            }
        }
    }
    }
    // Register after the underlying player/details so a pending navigation is cancelled first.
    BackHandler(enabled = active && opening != null) { ++openingGeneration; openJob?.cancel(); opening = null }
    if (sourcesOpen) DramaSourceSheet(state, onDismiss = { sourcesOpen = false }, onSelect = { key ->
        sourcesOpen = false
        vm.selectSource(key)
    }, onOpenApi = { sourcesOpen = false; onOpenApi() })
}

/** Keep the video session and scroll states alive without placing hidden tabs in the hit-test tree. */
@Composable
private fun KeepAliveDramaTab(visible: Boolean, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().layout { measurable, constraints ->
        val child = measurable.measure(constraints)
        layout(child.width, child.height) { if (visible) child.place(0, 0) }
    }) { content() }
}

@Composable
private fun DramaFeed(
    state: DramaHomeState, active: Boolean, bottomInset: Dp,
    onIndex: (Int) -> Unit, onRefresh: () -> Unit, onRetryDetail: (DramaItem) -> Unit,
    onFailure: (DramaItem) -> Unit, onPlayed: () -> Unit, onOpenPlayer: (DramaDetail, Int) -> Unit, onOpenApi: () -> Unit,
) {
    when {
        state.feedLoading -> DramaLoading("正在加载推荐短剧...", dark = true)
        state.feedError.isNotEmpty() -> DramaEmpty(state.feedError, dark = true, button = if (state.sources.isEmpty()) "配置接口" else "重试",
            onClick = if (state.sources.isEmpty()) onOpenApi else onRefresh)
        state.feed.isEmpty() -> DramaEmpty("暂无推荐内容", dark = true, button = "刷新", onClick = onRefresh)
        else -> key(state.feedGeneration) {
            val pager = rememberPagerState(initialPage = state.feedIndex.coerceIn(0, state.feed.lastIndex), pageCount = { state.feed.size })
            var lastSettled by remember { mutableIntStateOf(pager.settledPage) }
            var direction by remember { mutableIntStateOf(1) }
            var readyItemKey by remember { mutableStateOf<String?>(null) }
            val currentItemKey = state.feed.getOrNull(pager.settledPage)?.key
            LaunchedEffect(pager, active) {
                if (active) snapshotFlow { pager.settledPage }.distinctUntilChanged().collect {
                    if (it != lastSettled) direction = if (it > lastSettled) 1 else -1
                    lastSettled = it
                    onIndex(it)
                }
            }
            val nextIndex = when {
                pager.targetPage != pager.settledPage -> pager.targetPage
                pager.isScrollInProgress && pager.currentPageOffsetFraction < -.05f -> pager.settledPage - 1
                pager.isScrollInProgress && pager.currentPageOffsetFraction > .05f -> pager.settledPage + 1
                else -> pager.settledPage + direction
            }
            VerticalPager(
                state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1,
                key = { index -> state.feed[index].key },
            ) { index ->
                val item = state.feed[index]
                val detail = state.feedDetails[item.key]
                val error = state.feedDetailErrors[item.key]
                val current = pager.settledPage == index
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    when {
                        detail != null -> ShortDramaPlayer(
                            detail = detail, initialEpisode = 0, initialSource = 0,
                            active = active && current && !pager.isScrollInProgress, bottomInset = bottomInset, feedMode = true,
                            prepare = active && (current || (index == nextIndex && readyItemKey == currentItemKey)), preloadOnly = !current,
                            onBack = {}, onDetails = { onOpenPlayer(it, 0) }, onComments = { _, _ -> },
                            onOpenPlayer = onOpenPlayer,
                            onPlaybackError = { if (current) { onIndex(index); onFailure(item) } }, onPlaybackStarted = onPlayed,
                            onReadyForPreload = { ready ->
                                if (ready) readyItemKey = item.key
                                else if (readyItemKey == item.key) readyItemKey = null
                            },
                        )
                        else -> {
                            if (item.pic.isNotBlank()) AsyncImage(
                                model = rememberPicModel(item.pic), contentDescription = item.name,
                                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), alpha = .5f,
                            )
                            if (error == null) DramaLoading("加载中...", dark = true)
                            else {
                                DramaEmpty(error, dark = true, button = "重试", onClick = { onRetryDetail(item) })
                                LaunchedEffect(item.key, active, current, error, pager.isScrollInProgress) {
                                    if (active && current && !pager.isScrollInProgress) { delay(1000); onIndex(index); onFailure(item) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DramaBottomBar(tab: Int, bottomPadding: Dp, onSelect: (Int) -> Unit, onSources: () -> Unit, onExit: () -> Unit, modifier: Modifier = Modifier) {
    val immersive = tab == 0
    val inactive = if (immersive) Color.White.copy(alpha = .6f) else MaterialTheme.colorScheme.onSurfaceVariant
    val active = if (immersive) Color.White else DramaOrange
    val haptic = LocalHapticFeedback.current
    Column(modifier.fillMaxWidth().background(if (immersive) Color.Black.copy(alpha = .4f) else MaterialTheme.colorScheme.surface)) {
        if (!immersive) HorizontalDivider(thickness = .5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .3f))
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            @Composable
            fun RowScope.tabButton(index: Int, name: String, icon: ImageVector, selectedIcon: ImageVector) {
                val selected = tab == index
                Column(Modifier.weight(1f).fillMaxHeight().clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSelect(index)
                }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(if (selected) selectedIcon else icon, name, Modifier.size(22.dp), tint = if (selected) active else inactive)
                    Spacer(Modifier.height(2.dp))
                    Text(name, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, color = if (selected) active else inactive)
                }
            }
            tabButton(0, "推荐", Icons.Outlined.LocalFireDepartment, Icons.Rounded.LocalFireDepartment)
            tabButton(1, "剧场", Icons.Outlined.Movie, Icons.Rounded.Movie)
            Box(Modifier.weight(1f).fillMaxHeight().clickable(onClick = onSources), contentAlignment = Alignment.Center) {
                Box(Modifier.clip(RoundedCornerShape(10.dp)).background(DramaOrange).padding(6.dp)) {
                    Icon(Icons.Rounded.SwapHoriz, "选择短剧源", Modifier.size(18.dp), tint = Color.White)
                }
            }
            tabButton(2, "历史", Icons.Outlined.History, Icons.Rounded.History)
            Column(Modifier.weight(1f).fillMaxHeight().clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onExit()
            }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(Icons.Outlined.Home, "首页", Modifier.size(22.dp), tint = inactive)
                Spacer(Modifier.height(2.dp))
                Text("首页", fontSize = 10.sp, lineHeight = 12.sp, color = inactive)
            }
        }
        Spacer(Modifier.height(bottomPadding))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DramaSourceSheet(state: DramaHomeState, onDismiss: () -> Unit, onSelect: (String) -> Unit, onOpenApi: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface, dragHandle = null) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.5f)) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp, bottom = 8.dp).width(40.dp).height(4.dp)
                .clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.outlineVariant))
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("选择短剧源", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("${state.sources.size} 个源", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider(thickness = .5.dp)
            if (state.sources.isEmpty()) DramaEmpty("没有找到短剧源", button = "配置接口", onClick = onOpenApi)
            else LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                items(state.sources, key = { it.key }) { source ->
                    val selected = state.sourceKey == source.key
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (selected) DramaOrange.copy(alpha = .1f) else Color.Transparent)
                        .clickable { onSelect(source.key) }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (selected) Icons.Rounded.CheckCircle else Icons.Outlined.Circle, null, Modifier.size(24.dp),
                            tint = if (selected) DramaOrange else MaterialTheme.colorScheme.outlineVariant)
                        Spacer(Modifier.width(16.dp))
                        Text(source.name, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) DramaOrange else MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
internal fun DramaLoading(label: String = "", dark: Boolean = false) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(Modifier.size(28.dp), color = DramaOrange, strokeWidth = 2.5.dp)
            if (label.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text(label, color = if (dark) Color.Gray else MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
            }
        }
    }
}

@Composable
internal fun DramaEmpty(message: String, subtitle: String = "", dark: Boolean = false, button: String = "", onClick: () -> Unit = {}) {
    Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Outlined.MovieFilter, null, Modifier.size(48.dp), tint = if (dark) Color.Gray else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .4f))
            Spacer(Modifier.height(16.dp))
            Text(message, color = if (dark) Color.LightGray else MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
            if (subtitle.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Text(subtitle, fontSize = 12.sp, color = if (dark) Color.Gray else MaterialTheme.colorScheme.onSurfaceVariant) }
            if (button.isNotEmpty()) { Spacer(Modifier.height(16.dp)); Button(onClick = onClick, colors = ButtonDefaults.buttonColors(containerColor = DramaOrange)) { Text(button) } }
        }
    }
}
