package com.github.tvbox.osc.mobile.ui.shortdrama

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.outlined.MovieFilter
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.data.shortdrama.*
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.ceil

@Composable
internal fun DramaTheater(
    state: DramaHomeState, bottomInset: Dp, onRetry: () -> Unit, onRefresh: () -> Unit,
    onLoadMore: () -> Unit, onSelectCategory: (String) -> Unit, onMoveCategory: (Int) -> Unit,
    onSelectFilter: (String, String) -> Unit, onBackFolder: () -> Unit, onItem: (DramaItem) -> Unit,
    onSearch: () -> Unit, onOpenApi: () -> Unit,
) {
    val large = LocalConfiguration.current.screenWidthDp >= 600
    val haptic = LocalHapticFeedback.current
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Box(Modifier.fillMaxWidth().padding(horizontal = if (large) 20.dp else 16.dp).padding(top = 6.dp, bottom = 4.dp)
            .height(if (large) 44.dp else 38.dp).clip(RoundedCornerShape(10.dp)).background(dramaInputColor()).clickable(onClick = onSearch)) {
            Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, Modifier.size(if (large) 22.dp else 20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Text("搜索短剧...", fontSize = if (large) 15.sp else 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        when {
            state.homeLoading -> DramaLoading()
            state.homeError.isNotEmpty() -> DramaEmpty(state.homeError, button = if (state.sources.isEmpty()) "配置接口" else "重试",
                onClick = if (state.sources.isEmpty()) onOpenApi else onRetry)
            state.categories.isEmpty() -> DramaEmpty("暂无分类数据", button = "刷新", onClick = onRetry)
            else -> {
                if (state.levels.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().height(if (large) 48.dp else 42.dp).padding(horizontal = if (large) 16.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.clickable(onClick = onBackFolder).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBackIos, "返回上一级", Modifier.size(16.dp), tint = DramaAccent)
                            Spacer(Modifier.width(4.dp)); Text("返回", fontSize = 13.sp, color = DramaAccent)
                        }
                        Spacer(Modifier.width(6.dp)); Text(state.folderTitle, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    val tabs = rememberLazyListState()
                    LaunchedEffect(state.selectedCategory, state.categories) {
                        val index = state.categories.indexOfFirst { it.id == state.selectedCategory }
                        if (index >= 0) tabs.animateScrollToItem(index, -80)
                    }
                    LazyRow(state = tabs, modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp).height(if (large) 48.dp else 42.dp),
                        contentPadding = PaddingValues(horizontal = if (large) 20.dp else 16.dp), horizontalArrangement = Arrangement.spacedBy(if (large) 12.dp else 10.dp)) {
                        itemsIndexed(state.categories, key = { index, item -> "${item.id}#$index" }) { _, category ->
                            val selected = category.id == state.selectedCategory
                            Surface(shape = RoundedCornerShape(10.dp), color = if (selected) DramaAccent else Color.Transparent,
                                border = if (selected) null else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .25f)),
                                modifier = Modifier.fillMaxHeight().clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSelectCategory(category.id)
                                }) {
                                Box(Modifier.padding(horizontal = if (large) 18.dp else 14.dp), contentAlignment = Alignment.Center) {
                                    Text(category.name, fontSize = if (large) 14.sp else 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                    }
                }
                key(state.sourceKey, state.selectedCategory, state.levels.size) {
                    Box(Modifier.weight(1f).fillMaxWidth().pointerInput(state.categories, state.selectedCategory) {
                        var tracker = VelocityTracker()
                        var distance = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { tracker = VelocityTracker(); distance = 0f },
                            onHorizontalDrag = { change, drag -> tracker.addPosition(change.uptimeMillis, change.position); distance += drag; change.consume() },
                            onDragEnd = {
                                val velocity = tracker.calculateVelocity().x
                                if (velocity > 300 || distance > 80) onMoveCategory(-1)
                                else if (velocity < -300 || distance < -80) onMoveCategory(1)
                            },
                        )
                    }) {
                        when {
                            state.listLoading -> DramaLoading()
                            state.listError.isNotEmpty() && state.items.isEmpty() -> DramaEmpty(state.listError, button = "重试", onClick = onRefresh)
                            else -> DramaItemCollection(
                                items = state.items, folderMode = state.levels.isNotEmpty(), bottomInset = bottomInset,
                                loadingMore = state.loadingMore, hasMore = state.hasMore,
                                onRefresh = onRefresh, onMore = onLoadMore, onItem = onItem,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DramaItemCollection(
    items: List<DramaItem>, folderMode: Boolean, bottomInset: Dp,
    loadingMore: Boolean, hasMore: Boolean, onRefresh: () -> Unit, onMore: () -> Unit, onItem: (DramaItem) -> Unit,
) {
    val width = LocalConfiguration.current.screenWidthDp
    val large = width >= 600
    val horizontal = if (large && !folderMode) 20.dp else 12.dp
    val grid = rememberLazyGridState()
    val list = rememberLazyListState()
    val currentMore by rememberUpdatedState(onMore)
    LaunchedEffect(items.size, loadingMore, hasMore, folderMode) {
        if (!hasMore || loadingMore) return@LaunchedEffect
        snapshotFlow {
            val last = if (folderMode) list.layoutInfo.visibleItemsInfo.lastOrNull()?.index else grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index
            last != null && last >= items.size - 5
        }.distinctUntilChanged().collect { if (it) currentMore() }
    }
    PullToRefreshBox(isRefreshing = false, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        when {
            items.isEmpty() -> DramaEmpty("暂无内容")
            folderMode -> LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = horizontal, end = horizontal, top = 8.dp, bottom = bottomInset + 16.dp)) {
                itemsIndexed(items, key = { index, item -> "${item.key}#$index" }) { _, item -> DramaListTile(item, onClick = { onItem(item) }) }
                if (loadingMore) item { DramaMoreLoading() }
            }
            else -> {
                val maximum = when { width >= 1200 -> 220; width >= 900 -> 200; width >= 600 -> 170; else -> 130 }
                val columns = ceil((width - horizontal.value * 2) / maximum).toInt().coerceAtLeast(1)
                LazyVerticalGrid(state = grid, columns = GridCells.Fixed(columns), modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = horizontal, end = horizontal, top = 8.dp, bottom = bottomInset + 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (large) 14.dp else 10.dp), verticalArrangement = Arrangement.spacedBy(if (large) 16.dp else 12.dp)) {
                    gridItemsIndexed(items, key = { index, item -> "${item.key}#$index" }) { _, item -> DramaPosterCard(item, onClick = { onItem(item) }) }
                    if (loadingMore) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { DramaMoreLoading() }
                }
            }
        }
    }
}

@Composable
private fun DramaPosterCard(item: DramaItem, onClick: () -> Unit) {
    val width = LocalConfiguration.current.screenWidthDp
    val large = width >= 600
    Column(Modifier.fillMaxWidth().aspectRatio(.52f).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(if (large) 10.dp else 8.dp)).background(dramaInputColor())) {
            DramaPoster(item, Modifier.fillMaxSize())
            if (item.remarks.isNotEmpty()) {
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .72f))))
                    .padding(start = 5.dp, end = 5.dp, top = 16.dp, bottom = 5.dp)) {
                    Text(stripDramaHtml(item.remarks), color = Color.White, fontSize = when { width >= 900 -> 11.sp; large -> 10.sp; else -> 9.sp }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (item.isFolder) Icon(Icons.Rounded.FolderOpen, null, Modifier.align(Alignment.Center).size(36.dp), tint = DramaAccent)
        }
        Spacer(Modifier.height(if (large) 7.dp else 5.dp))
        Text(stripDramaHtml(item.name), fontSize = when { width >= 1200 -> 15.sp; large -> 14.sp; else -> 13.sp },
            lineHeight = if (large) 19.sp else 18.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.height(if (large) 38.dp else 36.dp))
    }
}

@Composable
internal fun DramaPoster(item: DramaItem, modifier: Modifier = Modifier, folderIcon: Boolean = false) {
    Box(modifier.background(dramaInputColor()), contentAlignment = Alignment.Center) {
        Icon(if (item.isFolder && folderIcon) Icons.Rounded.Folder else Icons.Outlined.MovieFilter, null,
            Modifier.size(if (folderIcon) 28.dp else 32.dp), tint = if (item.isFolder && folderIcon) DramaAccent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .3f))
        if (item.pic.isNotBlank() && !(item.isFolder && folderIcon)) AsyncImage(
            model = rememberPicModel(item.pic), contentDescription = item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
internal fun DramaListTile(item: DramaItem, onClick: () -> Unit, search: Boolean = false) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(if (search) 10.dp else 8.dp))
        .background(if (search) MaterialTheme.colorScheme.surface else Color.Transparent).clickable(onClick = onClick)
        .padding(horizontal = if (search) 10.dp else 4.dp, vertical = if (search) 10.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
        DramaPoster(item, Modifier.width(70.dp).height(94.dp).clip(RoundedCornerShape(if (search) 6.dp else 8.dp)), folderIcon = !search)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stripDramaHtml(item.name), fontSize = if (search) 15.sp else 14.sp, fontWeight = if (search) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = if (search) 1 else 2, overflow = TextOverflow.Ellipsis)
            if (item.remarks.isNotBlank()) { Spacer(Modifier.height(4.dp)); Text(stripDramaHtml(item.remarks), fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (search && item.year.isNotBlank()) { Spacer(Modifier.height(4.dp)); Text(item.year, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .7f)) }
        }
        Spacer(Modifier.width(8.dp))
        Icon(if (item.isFolder) Icons.Rounded.ChevronRight else if (search) Icons.Rounded.ChevronRight else Icons.Rounded.PlayCircleOutline, null,
            Modifier.size(20.dp), tint = if (item.isFolder) DramaAccent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .6f))
    }
}

@Composable
internal fun DramaSearchScreen(sourceKey: String, initial: String, onBack: () -> Unit, onItem: (DramaItem) -> Unit) {
    val scope = rememberCoroutineScope()
    var keyword by remember(sourceKey) { mutableStateOf(initial) }
    var searched by remember(sourceKey) { mutableStateOf(false) }
    var loading by remember(sourceKey) { mutableStateOf(false) }
    var error by remember(sourceKey) { mutableStateOf("") }
    var results by remember(sourceKey) { mutableStateOf<List<DramaItem>>(emptyList()) }
    var job by remember { mutableStateOf<Job?>(null) }
    var request by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    fun search() {
        val query = keyword.trim()
        if (query.isEmpty()) return
        keyboard?.hide()
        job?.cancel()
        val generation = ++request
        searched = true; loading = true; error = ""
        job = scope.launch {
            try {
                val page = ShortDramaRepository.search(sourceKey, query, 1)
                if (generation == request) results = page.items
            } catch (failure: Throwable) {
                if (failure is CancellationException) throw failure
                if (generation == request) error = failure.message ?: "搜索失败"
            } finally { if (generation == request) loading = false }
        }
    }
    LaunchedEffect(sourceKey) { if (initial.isNotBlank()) search() else { delay(100); focus.requestFocus() } }
    DisposableEffect(Unit) { onDispose { job?.cancel() } }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(DramaBackground).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(value = keyword, onValueChange = { keyword = it }, modifier = Modifier.weight(1f).heightIn(min = 44.dp).focusRequester(focus),
                singleLine = true, placeholder = { Text("搜索短剧", fontSize = 14.sp) }, leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(20.dp)) },
                trailingIcon = { if (keyword.isNotEmpty()) IconButton(onClick = { keyword = "" }) { Icon(Icons.Rounded.Cancel, "清空关键词", Modifier.size(18.dp)) } },
                shape = RoundedCornerShape(10.dp), textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
                colors = TextFieldDefaults.colors(focusedContainerColor = dramaInputColor(), unfocusedContainerColor = dramaInputColor(),
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, cursorColor = DramaAccent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search() }))
            TextButton(onClick = onBack) { Text("取消", fontSize = 15.sp, color = DramaAccent) }
        }
        when {
            loading -> DramaLoading("搜索中...")
            error.isNotEmpty() -> DramaEmpty(error, button = "重试", onClick = { search() })
            !searched -> DramaEmpty("输入关键词搜索短剧")
            results.isEmpty() -> DramaEmpty("未找到相关短剧", subtitle = "换个关键词试试")
            else -> LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { Text("找到 ${results.size} 部短剧", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .6f), modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)) }
                itemsIndexed(results, key = { index, item -> "${item.key}#$index" }) { _, item -> DramaListTile(item, onClick = { onItem(item) }, search = true) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DramaFolderScreen(folder: DramaItem, onBack: () -> Unit, onItem: (DramaItem) -> Unit) {
    val scope = rememberCoroutineScope()
    var items by remember(folder.key) { mutableStateOf<List<DramaItem>>(emptyList()) }
    var loading by remember(folder.key) { mutableStateOf(true) }
    var more by remember(folder.key) { mutableStateOf(false) }
    var error by remember(folder.key) { mutableStateOf("") }
    var page by remember(folder.key) { mutableIntStateOf(0) }
    var hasMore by remember(folder.key) { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    var job by remember { mutableStateOf<Job?>(null) }
    fun load(append: Boolean = false) {
        if (append && (loading || more || !hasMore)) return
        job?.cancel()
        val request = ++generation
        val next = if (append) page + 1 else 1
        loading = !append; more = append; error = ""
        job = scope.launch {
            try {
                val result = ShortDramaRepository.category(folder.sourceKey, folder.id, next)
                if (generation != request) return@launch
                items = if (append) (items + result.items).distinctBy { it.key } else result.items
                page = next
                hasMore = result.items.isNotEmpty() && (result.pageCount <= 0 || next < result.pageCount)
            } catch (failure: Throwable) {
                if (failure is CancellationException) throw failure
                if (generation == request) error = failure.message ?: "加载失败"
            } finally { if (generation == request) { loading = false; more = false } }
        }
    }
    LaunchedEffect(folder.key) { load() }
    DisposableEffect(folder.key) { onDispose { job?.cancel() } }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(DramaBackground).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBackIos, "返回", Modifier.size(20.dp)) }
            Text(folder.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        when {
            loading -> DramaLoading()
            error.isNotEmpty() && items.isEmpty() -> DramaEmpty(error, button = "重试", onClick = { load() })
            else -> DramaItemCollection(items, folderMode = true, bottomInset = 8.dp, loadingMore = more, hasMore = hasMore,
                onRefresh = { load() }, onMore = { load(true) }, onItem = onItem)
        }
    }
}

@Composable
private fun DramaMoreLoading() {
    Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(24.dp), color = DramaAccent, strokeWidth = 2.5.dp)
    }
}

@Composable
internal fun dramaInputColor(): Color = if (MaterialTheme.colorScheme.surface.luminance() < .5f) Color(0xFF2A2A2A) else Color(0xFFF0EDE8)

internal fun stripDramaHtml(text: String): String = android.text.Html.fromHtml(text, android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()
