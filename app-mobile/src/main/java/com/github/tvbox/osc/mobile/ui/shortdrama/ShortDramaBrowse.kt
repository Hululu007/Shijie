package com.github.tvbox.osc.mobile.ui.shortdrama

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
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
    val palette = dramaPalette()
    val horizontal = if (large) 20.dp else 16.dp
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = horizontal, end = horizontal, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("剧场", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = palette.text)
            Spacer(Modifier.width(14.dp))
            Row(Modifier.weight(1f).height(if (large) 40.dp else 36.dp).clip(CircleShape).background(palette.fill)
                .clickable(onClick = onSearch).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, Modifier.size(19.dp), tint = palette.tertiary)
                Spacer(Modifier.width(6.dp))
                Text(state.sourceName.takeIf { it.isNotBlank() }?.let { "在 $it 中搜索" } ?: "搜索短剧", Modifier.weight(1f),
                    fontSize = 14.sp, color = palette.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        when {
            state.homeLoading -> DramaGridSkeleton(if (large) 5 else 3, horizontal, palette)
            state.homeError.isNotEmpty() -> DramaEmpty(state.homeError, button = if (state.sources.isEmpty()) "配置接口" else "重试",
                onClick = if (state.sources.isEmpty()) onOpenApi else onRetry, icon = Icons.Rounded.CloudOff)
            state.categories.isEmpty() -> DramaEmpty("暂无分类数据", button = "刷新", onClick = onRetry)
            else -> {
                if (state.levels.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = horizontal - 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.clip(CircleShape).background(palette.fill).clickable(onClick = onBackFolder)
                            .padding(start = 10.dp, end = 12.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBackIos, "返回上一级", Modifier.size(13.dp), tint = palette.text)
                            Spacer(Modifier.width(2.dp)); Text("返回", fontSize = 13.sp, color = palette.text)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(state.folderTitle, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.text,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    val tabs = rememberLazyListState()
                    LaunchedEffect(state.selectedCategory, state.categories) {
                        val index = state.categories.indexOfFirst { it.id == state.selectedCategory }
                        if (index >= 0) tabs.animateScrollToItem(index, -120)
                    }
                    LazyRow(state = tabs, modifier = Modifier.fillMaxWidth().height(if (large) 46.dp else 42.dp),
                        contentPadding = PaddingValues(horizontal = horizontal - 2.dp), horizontalArrangement = Arrangement.spacedBy(if (large) 24.dp else 20.dp)) {
                        itemsIndexed(state.categories, key = { index, item -> "${item.id}#$index" }) { _, category ->
                            DramaTab(category.name, category.id == state.selectedCategory, palette, onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSelectCategory(category.id)
                            })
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
                            state.listLoading -> if (state.levels.isNotEmpty()) DramaListSkeleton(palette) else DramaGridSkeleton(if (large) 5 else 3, horizontal, palette)
                            state.listError.isNotEmpty() && state.items.isEmpty() -> DramaEmpty(state.listError, button = "重试", onClick = onRefresh, icon = Icons.Rounded.CloudOff)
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
    val palette = dramaPalette()
    val horizontal = if (large) 20.dp else 16.dp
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
            items.isEmpty() -> DramaEmpty("暂无内容", subtitle = "下拉刷新试试")
            folderMode -> LazyColumn(state = list, modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = horizontal, end = horizontal, top = 6.dp, bottom = bottomInset + 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(items, key = { index, item -> "${item.key}#$index" }) { _, item -> DramaListTile(item, onClick = { onItem(item) }) }
                if (loadingMore) item { DramaMoreLoading(palette) }
                else if (!hasMore && items.size > 8) item { DramaEndFooter(palette) }
            }
            else -> {
                val maximum = when { width >= 1200 -> 200; width >= 900 -> 180; width >= 600 -> 160; else -> 130 }
                val columns = ceil((width - horizontal.value * 2) / maximum).toInt().coerceAtLeast(1)
                LazyVerticalGrid(state = grid, columns = GridCells.Fixed(columns), modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = horizontal, end = horizontal, top = 6.dp, bottom = bottomInset + 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (large) 14.dp else 10.dp), verticalArrangement = Arrangement.spacedBy(if (large) 18.dp else 14.dp)) {
                    gridItemsIndexed(items, key = { index, item -> "${item.key}#$index" }) { _, item -> DramaPosterCard(item, palette, onClick = { onItem(item) }) }
                    if (loadingMore) item(span = { GridItemSpan(maxLineSpan) }) { DramaMoreLoading(palette) }
                    else if (!hasMore && items.size > 9) item(span = { GridItemSpan(maxLineSpan) }) { DramaEndFooter(palette) }
                }
            }
        }
    }
}

@Composable
private fun DramaEndFooter(palette: DramaPalette) {
    Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Box(Modifier.width(28.dp).height(.5.dp).background(palette.tertiary.copy(alpha = .5f)))
        Text("已经到底了", Modifier.padding(horizontal = 10.dp), fontSize = 12.sp, color = palette.tertiary)
        Box(Modifier.width(28.dp).height(.5.dp).background(palette.tertiary.copy(alpha = .5f)))
    }
}

@Composable
private fun DramaPosterCard(item: DramaItem, palette: DramaPalette, onClick: () -> Unit) {
    val width = LocalConfiguration.current.screenWidthDp
    val large = width >= 600
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(.72f).clip(RoundedCornerShape(8.dp)).background(palette.fill)) {
            DramaPoster(item, Modifier.fillMaxSize())
            val remarks = stripDramaHtml(item.remarks)
            if (remarks.isNotEmpty()) {
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .66f))))
                    .padding(start = 7.dp, end = 7.dp, top = 22.dp, bottom = 6.dp)) {
                    Text(remarks, color = Color.White, fontSize = if (large) 11.sp else 10.5.sp, lineHeight = 13.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, style = DramaVideoText)
                }
            }
            if (item.isFolder) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(5.dp))
                .background(Color.Black.copy(alpha = .5f)).padding(horizontal = 5.dp, vertical = 2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.FolderOpen, null, Modifier.size(11.dp), tint = Color.White)
                    Spacer(Modifier.width(2.dp)); Text("合集", fontSize = 9.5.sp, lineHeight = 11.sp, color = Color.White)
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(stripDramaHtml(item.name), fontSize = when { width >= 1200 -> 15.sp; large -> 14.sp; else -> 13.5.sp },
            lineHeight = if (large) 19.sp else 18.sp, fontWeight = FontWeight.Medium, color = palette.text,
            maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 1.dp))
    }
}

@Composable
internal fun DramaPoster(item: DramaItem, modifier: Modifier = Modifier, folderIcon: Boolean = false) {
    val palette = dramaPalette()
    Box(modifier.background(palette.fill), contentAlignment = Alignment.Center) {
        Icon(if (item.isFolder && folderIcon) Icons.Rounded.Folder else Icons.Outlined.MovieFilter, null,
            Modifier.size(if (folderIcon) 28.dp else 30.dp), tint = if (item.isFolder && folderIcon) palette.accent else palette.tertiary.copy(alpha = .6f))
        if (item.pic.isNotBlank() && !(item.isFolder && folderIcon)) AsyncImage(
            model = rememberPicModel(item.pic), contentDescription = item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
internal fun DramaListTile(item: DramaItem, onClick: () -> Unit, search: Boolean = false) {
    val palette = dramaPalette()
    val shape = RoundedCornerShape(12.dp)
    Row(Modifier.fillMaxWidth().clip(shape)
        .then(if (search && palette.wallpaper) Modifier.background(palette.card) else Modifier)
        .clickable(onClick = onClick)
        .padding(horizontal = if (search && palette.wallpaper) 10.dp else 2.dp, vertical = if (search) 10.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        DramaPoster(item, Modifier.width(if (search) 78.dp else 66.dp).aspectRatio(.72f).clip(RoundedCornerShape(8.dp)), folderIcon = !search)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stripDramaHtml(item.name), fontSize = if (search) 16.sp else 15.sp, lineHeight = if (search) 21.sp else 20.sp,
                fontWeight = FontWeight.SemiBold, color = palette.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val meta = listOf(stripDramaHtml(item.remarks), item.year.takeIf { search }.orEmpty(), item.type.takeIf { search }.orEmpty())
                .filter { it.isNotBlank() }.joinToString(" · ")
            if (meta.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(meta, fontSize = 12.5.sp, color = palette.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (search) {
                val content = stripDramaHtml(item.content)
                if (content.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(content, fontSize = 12.sp, lineHeight = 17.sp, color = palette.tertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        when {
            item.isFolder -> Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = palette.tertiary)
            search -> DramaPillButton("播放", onClick, compact = true, icon = Icons.Rounded.PlayArrow)
            else -> Icon(Icons.Rounded.PlayCircleOutline, null, Modifier.size(22.dp), tint = palette.tertiary)
        }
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
    DramaPageBackdrop {
        val palette = dramaPalette()
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 6.dp, top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBackIos, "返回", Modifier.size(20.dp), tint = palette.text) }
                Row(Modifier.weight(1f).height(38.dp).clip(CircleShape).background(palette.fill).padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Search, null, Modifier.size(19.dp), tint = palette.tertiary)
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (keyword.isEmpty()) Text("搜索短剧名称", fontSize = 14.sp, color = palette.tertiary, maxLines = 1)
                        BasicTextField(value = keyword, onValueChange = { keyword = it }, singleLine = true,
                            textStyle = TextStyle(fontSize = 14.sp, color = palette.text), cursorBrush = SolidColor(palette.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search() }),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus))
                    }
                    if (keyword.isNotEmpty()) Box(Modifier.size(30.dp).clip(CircleShape).clickable { keyword = "" }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Cancel, "清空关键词", Modifier.size(17.dp), tint = palette.tertiary)
                    }
                }
                Text("搜索", Modifier.clip(CircleShape).clickable { search() }.padding(horizontal = 12.dp, vertical = 8.dp),
                    fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (keyword.isBlank()) palette.tertiary else palette.accent)
                Text("取消", Modifier.clip(CircleShape).clickable(onClick = onBack).padding(start = 2.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                    fontSize = 15.sp, color = palette.secondary)
            }
            when {
                loading -> DramaListSkeleton(palette)
                error.isNotEmpty() -> DramaEmpty(error, button = "重试", onClick = { search() }, icon = Icons.Rounded.CloudOff)
                !searched -> DramaEmpty("搜索你想看的短剧", subtitle = "输入剧名后点击键盘上的搜索", icon = Icons.Rounded.Search)
                results.isEmpty() -> DramaEmpty("未找到相关短剧", subtitle = "换个关键词试试", icon = Icons.Rounded.SearchOff)
                else -> LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(if (palette.wallpaper) 10.dp else 2.dp)) {
                    item {
                        Text("共找到 ${results.size} 部相关短剧", fontSize = 12.5.sp, color = palette.tertiary,
                            modifier = Modifier.padding(start = 2.dp, top = 2.dp, bottom = 6.dp))
                    }
                    itemsIndexed(results, key = { index, item -> "${item.key}#$index" }) { _, item -> DramaListTile(item, onClick = { onItem(item) }, search = true) }
                }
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
    DramaPageBackdrop {
        val palette = dramaPalette()
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBackIos, "返回", Modifier.size(20.dp), tint = palette.text) }
                Column(Modifier.weight(1f)) {
                    Text(stripDramaHtml(folder.name), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = palette.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (items.isNotEmpty()) Text("${items.size}${if (hasMore) "+" else ""} 部", fontSize = 11.sp, color = palette.tertiary)
                }
            }
            when {
                loading -> DramaListSkeleton(palette)
                error.isNotEmpty() && items.isEmpty() -> DramaEmpty(error, button = "重试", onClick = { load() }, icon = Icons.Rounded.CloudOff)
                else -> DramaItemCollection(items, folderMode = true, bottomInset = 8.dp, loadingMore = more, hasMore = hasMore,
                    onRefresh = { load() }, onMore = { load(true) }, onItem = onItem)
            }
        }
    }
}

internal fun stripDramaHtml(text: String): String = android.text.Html.fromHtml(text, android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()
