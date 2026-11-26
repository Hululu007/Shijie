package com.github.tvbox.osc.mobile.plugins.manager.files

import androidx.compose.foundation.shape.RoundedCornerShape
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.theme.themedShape
import java.util.Calendar
import java.util.Date

private enum class SortMode(val label: String, val defaultDescending: Boolean) {
    NAME("名称", false), DATE("修改时间", true), SIZE("大小", true),
}

/** Folders first, then files; both already filtered and ordered for display. */
private class FileSections(val folders: List<BrowserFile>, val files: List<BrowserFile>) {
    val isEmpty get() = folders.isEmpty() && files.isEmpty()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FileBrowserScreen(
    state: FileBrowserState,
    onChooseFolder: () -> Unit,
    onUp: () -> Unit,
    onJump: (Int) -> Unit,
    onRefresh: () -> Unit,
    onOpen: (BrowserFile) -> Unit,
    onCreateFolder: (String) -> Unit,
    onDismissMessage: () -> Unit,
    onOpenExtensions: () -> Unit,
    onExit: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var creating by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable(state.folder?.toString()) { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(SortMode.NAME) }
    var descending by rememberSaveable { mutableStateOf(false) }
    var grid by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    val sections = remember(state.files, query, sort, descending) { arrange(state.files, query, sort, descending) }
    val stats = remember(state.files) { folderStats(state.files) }
    val chooseSort: (SortMode) -> Unit = { mode ->
        descending = if (mode == sort) !descending else mode.defaultDescending
        sort = mode
    }
    val closeSearch = { searching = false; query = "" }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        onDismissMessage()
    }
    BackHandler {
        when {
            searching -> closeSearch()
            state.depth > 0 -> onUp()
            else -> onExit()
        }
    }

    Surface(Modifier.fillMaxSize(), color = colors.background) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            val split = maxWidth > maxHeight && maxWidth >= 560.dp
            val sideWidth = (maxWidth * 0.32f).coerceIn(260.dp, 340.dp)
            val body: @Composable (Modifier) -> Unit = { modifier ->
                PullToRefreshBox(
                    isRefreshing = state.loading && state.files.isNotEmpty(),
                    onRefresh = onRefresh,
                    modifier = modifier,
                ) {
                    BrowserBody(state, sections, grid, query, onOpen, onChooseFolder, onRefresh, onCreate = { creating = true })
                }
            }
            when {
                state.folder == null -> WelcomePane(split, onChooseFolder, onOpenExtensions)
                split -> Row(Modifier.fillMaxSize()) {
                    SidePanel(
                        state, stats, onChooseFolder, onRefresh, onCreate = { creating = true }, onOpenExtensions,
                        Modifier.width(sideWidth).fillMaxHeight(),
                    )
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        Row(
                            Modifier.fillMaxWidth().height(64.dp).padding(start = 4.dp, end = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Breadcrumbs(state.path, onUp, onJump, Modifier.weight(1f))
                            SearchField(query, { query = it }, Modifier.width(220.dp))
                            SortMenu(sort, descending, chooseSort)
                            ViewToggle(grid) { grid = !grid }
                        }
                        body(Modifier.weight(1f).fillMaxWidth())
                    }
                }
                else -> Column(Modifier.fillMaxSize()) {
                    // A query carried over from the landscape layout stays visible so the filter is never hidden.
                    if (searching || query.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().height(60.dp).padding(start = 4.dp, end = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = closeSearch) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "关闭搜索") }
                            SearchField(query, { query = it }, Modifier.weight(1f), autoFocus = true)
                        }
                    } else {
                        Row(
                            Modifier.fillMaxWidth().height(60.dp).padding(end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BrowserTitle(onOpenExtensions, Modifier.weight(1f).padding(start = 20.dp))
                            IconButton(onClick = { searching = true }) { Icon(Icons.Rounded.Search, "搜索") }
                            ViewToggle(grid) { grid = !grid }
                            MoreMenu(
                                sort, descending, chooseSort,
                                canCreate = state.canCreate && !state.loading, canRefresh = !state.loading,
                                onCreate = { creating = true }, onRefresh = onRefresh, onChooseFolder = onChooseFolder,
                            )
                        }
                    }
                    Breadcrumbs(state.path, onUp, onJump, Modifier.fillMaxWidth().height(44.dp))
                    SummaryStrip(state, stats)
                    body(Modifier.weight(1f).fillMaxWidth())
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
        }
    }

    if (creating) CreateFolderDialog(onDismiss = { creating = false }, onCreate = { creating = false; onCreateFolder(it) })
}

@Composable
private fun BrowserTitle(onOpenExtensions: () -> Unit, modifier: Modifier = Modifier) {
    // 没装界面插件时这里就是首页：标题右边直接放「插件管理」，不用再靠长按标题这种隐藏手势找入口
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxHeight().combinedClickable(
            interactionSource = null, indication = null,
            onClick = {}, onLongClick = onOpenExtensions,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("文件管理", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Spacer(Modifier.width(12.dp))
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(colors.primary.copy(alpha = 0.12f))
                .clickable(onClick = onOpenExtensions)
                .padding(start = 10.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Extension, contentDescription = null, tint = colors.primary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(5.dp))
            Text("插件管理", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.primary, maxLines = 1)
        }
    }
}

@Composable
private fun BrowserBody(
    state: FileBrowserState,
    sections: FileSections,
    grid: Boolean,
    query: String,
    onOpen: (BrowserFile) -> Unit,
    onChooseFolder: () -> Unit,
    onRefresh: () -> Unit,
    onCreate: () -> Unit,
) {
    when {
        state.failed -> StatusPane(
            Icons.Rounded.ErrorOutline, MaterialTheme.colorScheme.error, "无法读取此文件夹", "访问授权可能已失效，请重新选择文件夹。",
            primary = "重新选择" to onChooseFolder, secondary = "重试" to onRefresh,
        )
        state.loading && state.files.isEmpty() -> SkeletonList()
        sections.isEmpty && query.isNotBlank() -> StatusPane(
            Icons.Rounded.SearchOff, MaterialTheme.colorScheme.onSurfaceVariant, "没有找到匹配的文件", "当前文件夹里没有名称包含“${query.trim()}”的项目。",
        )
        sections.isEmpty -> StatusPane(
            Icons.Rounded.FolderOpen, MaterialTheme.colorScheme.primary, "文件夹为空", "这里还没有任何文件。",
            primary = if (state.canCreate) "新建文件夹" to onCreate else null,
        )
        else -> Crossfade(grid, label = "file-layout") { asGrid ->
            if (asGrid) FileGrid(sections, onOpen) else FileList(sections, onOpen)
        }
    }
}

@Composable
private fun FileList(sections: FileSections, onOpen: (BrowserFile) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 24.dp)) {
        if (sections.folders.isNotEmpty()) {
            item(key = "#folders") { SectionLabel("文件夹", sections.folders.size) }
            items(sections.folders, key = { it.uri.toString() }) { FileRow(it) { onOpen(it) } }
        }
        if (sections.files.isNotEmpty()) {
            item(key = "#files") { SectionLabel("文件", sections.files.size) }
            items(sections.files, key = { it.uri.toString() }) { FileRow(it) { onOpen(it) } }
        }
    }
}

@Composable
private fun FileGrid(sections: FileSections, onOpen: (BrowserFile) -> Unit) {
    LazyVerticalGrid(
        GridCells.Adaptive(108.dp), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (sections.folders.isNotEmpty()) {
            item(key = "#folders", span = { GridItemSpan(maxLineSpan) }) { SectionLabel("文件夹", sections.folders.size, inset = 4.dp) }
            items(sections.folders, key = { it.uri.toString() }) { FileCell(it) { onOpen(it) } }
        }
        if (sections.files.isNotEmpty()) {
            item(key = "#files", span = { GridItemSpan(maxLineSpan) }) { SectionLabel("文件", sections.files.size, inset = 4.dp) }
            items(sections.files, key = { it.uri.toString() }) { FileCell(it) { onOpen(it) } }
        }
    }
}

@Composable
private fun SectionLabel(title: String, count: Int, inset: Dp = 10.dp) {
    Row(Modifier.fillMaxWidth().padding(start = inset, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(6.dp))
        Text("$count", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun FileRow(file: BrowserFile, onOpen: () -> Unit) {
    val context = LocalContext.current
    val kind = remember(file.name, file.mime) { fileKind(file) }
    Row(
        Modifier.fillMaxWidth().clip(themedShape(14.dp)).clickable(onClick = onOpen).padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KindTile(kind, 42.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(file.name, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            Spacer(Modifier.height(2.dp))
            Text(
                listOfNotNull(
                    if (file.directory) "文件夹" else Formatter.formatShortFileSize(context, file.size),
                    file.modified.takeIf { it > 0 }?.let(::formatTime),
                ).joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            )
        }
        if (file.directory) Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun FileCell(file: BrowserFile, onOpen: () -> Unit) {
    val context = LocalContext.current
    val kind = remember(file.name, file.mime) { fileKind(file) }
    Column(
        Modifier.fillMaxWidth().clip(themedShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onOpen).padding(horizontal = 10.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        KindTile(kind, 50.dp)
        Spacer(Modifier.height(10.dp))
        Text(
            file.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            if (file.directory) "文件夹" else Formatter.formatShortFileSize(context, file.size),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
        )
    }
}

@Composable
private fun KindTile(kind: FileKind, size: Dp) {
    val tint = kindColor(kind)
    Box(
        Modifier.size(size).clip(themedShape(size * 0.3f)).background(tint.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(kind.icon, null, Modifier.size(size * 0.52f), tint = tint)
    }
}

@Composable
private fun Breadcrumbs(path: List<String>, onUp: () -> Unit, onJump: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    LaunchedEffect(path.size) { if (path.isNotEmpty()) listState.animateScrollToItem(path.lastIndex) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (path.size > 1) {
            IconButton(onClick = onUp) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "上一级", Modifier.size(20.dp)) }
        } else {
            Spacer(Modifier.width(12.dp))
        }
        LazyRow(Modifier.weight(1f), state = listState, verticalAlignment = Alignment.CenterVertically, contentPadding = PaddingValues(end = 12.dp)) {
            itemsIndexed(path) { index, name ->
                val current = index == path.lastIndex
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (index > 0) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(16.dp), tint = colors.outline)
                    Row(
                        Modifier.clip(CircleShape)
                            .background(if (current) colors.primary.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable(enabled = !current) { onJump(index) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (index == 0) {
                            Icon(Icons.Rounded.SdStorage, null, Modifier.size(15.dp), tint = if (current) colors.primary else colors.onSurfaceVariant)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            name.ifBlank { "…" }, Modifier.widthIn(max = 180.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (current) colors.primary else colors.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SummaryStrip(state: FileBrowserState, stats: FolderStats) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var expanded by rememberSaveable { mutableStateOf(false) }
    val arrow by animateFloatAsState(if (expanded) 180f else 0f, label = "summary-arrow")
    val canExpand = stats.kinds.isNotEmpty()
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(themedShape(14.dp))
            .clickable(enabled = canExpand) { expanded = !expanded }
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (state.loading && state.files.isEmpty()) "正在读取…" else stats.summary(context),
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1,
            )
            if (canExpand) Icon(Icons.Rounded.ExpandMore, if (expanded) "收起类型分布" else "展开类型分布", Modifier.size(18.dp).rotate(arrow), tint = colors.outline)
        }
        if (canExpand) {
            Spacer(Modifier.height(8.dp))
            KindBar(stats, Modifier.fillMaxWidth().height(6.dp))
        }
        AnimatedVisibility(expanded && canExpand, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            FlowRow(
                Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                stats.kinds.forEach { share ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(kindColor(share.kind)))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "${share.kind.label} ${share.count}" + (share.bytes.takeIf { it > 0 }?.let { " · " + Formatter.formatShortFileSize(context, it) } ?: ""),
                            style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** Proportion of the folder's files by kind; weighted by size when sizes are known. */
@Composable
private fun KindBar(stats: FolderStats, modifier: Modifier = Modifier) {
    val bySize = stats.bytes > 0
    Row(modifier.clip(CircleShape), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        stats.kinds.forEach { share ->
            val weight = if (bySize) share.bytes.toFloat() / stats.bytes else share.count.toFloat() / stats.files
            if (weight > 0f) Box(Modifier.weight(weight.coerceAtLeast(0.012f)).fillMaxHeight().background(kindColor(share.kind)))
        }
    }
}

@Composable
private fun SidePanel(
    state: FileBrowserState,
    stats: FolderStats,
    onChooseFolder: () -> Unit,
    onRefresh: () -> Unit,
    onCreate: () -> Unit,
    onOpenExtensions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Column(modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 8.dp, bottom = 16.dp)) {
        BrowserTitle(onOpenExtensions, Modifier.fillMaxWidth().height(64.dp))
        Surface(shape = themedShape(18.dp), color = colors.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    KindTile(FileKind.FOLDER, 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(state.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (state.depth == 0) "已授权的文件夹" else "位于 ${state.path.getOrNull(state.depth - 1)?.ifBlank { null } ?: "上一级"}",
                            style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    if (state.loading && state.files.isEmpty()) "正在读取…" else stats.summary(context),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                )
                if (stats.kinds.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    KindBar(stats, Modifier.fillMaxWidth().height(8.dp))
                    Spacer(Modifier.height(12.dp))
                    stats.kinds.forEach { share ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(kindColor(share.kind)))
                            Spacer(Modifier.width(8.dp))
                            Text(share.kind.label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                            Text(
                                "${share.count} 项" + (share.bytes.takeIf { it > 0 }?.let { "  ·  " + Formatter.formatShortFileSize(context, it) } ?: ""),
                                style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        PanelAction(Icons.Rounded.FolderOpen, "切换文件夹", true, onChooseFolder)
        PanelAction(Icons.Rounded.CreateNewFolder, "新建文件夹", state.canCreate && !state.loading, onCreate)
        PanelAction(Icons.Rounded.Refresh, "刷新", !state.loading, onRefresh)
    }
}

@Composable
private fun PanelAction(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tint = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(themedShape(14.dp)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = if (enabled) colors.primary else tint)
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = tint)
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit, modifier: Modifier = Modifier, autoFocus: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(autoFocus) { if (autoFocus) focus.requestFocus() }
    Surface(modifier.height(44.dp), shape = CircleShape, color = colors.surfaceContainer) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text("搜索当前文件夹", style = MaterialTheme.typography.bodyMedium, color = colors.outline, maxLines = 1)
                BasicTextField(
                    query, onQuery, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                )
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQuery("") }, modifier = Modifier.size(36.dp)) { Icon(Icons.Rounded.Close, "清除", Modifier.size(18.dp)) }
            } else {
                Spacer(Modifier.width(10.dp))
            }
        }
    }
}

@Composable
private fun ViewToggle(grid: Boolean, onToggle: () -> Unit) {
    IconButton(onClick = onToggle) {
        Crossfade(grid, label = "view-toggle") { asGrid ->
            if (asGrid) Icon(Icons.AutoMirrored.Rounded.ViewList, "列表视图") else Icon(Icons.Rounded.GridView, "网格视图")
        }
    }
}

@Composable
private fun SortMenu(sort: SortMode, descending: Boolean, onSort: (SortMode) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, "排序") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SortItems(sort, descending) { open = false; onSort(it) }
        }
    }
}

@Composable
private fun SortItems(sort: SortMode, descending: Boolean, onSort: (SortMode) -> Unit) {
    SortMode.entries.forEach { mode ->
        val selected = mode == sort
        DropdownMenuItem(
            text = { Text("按${mode.label}") },
            onClick = { onSort(mode) },
            leadingIcon = { if (selected) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary) else Spacer(Modifier.size(24.dp)) },
            trailingIcon = if (selected) {
                { Icon(if (descending) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward, if (descending) "降序" else "升序", Modifier.size(18.dp)) }
            } else null,
        )
    }
}

@Composable
private fun MoreMenu(
    sort: SortMode,
    descending: Boolean,
    onSort: (SortMode) -> Unit,
    canCreate: Boolean,
    canRefresh: Boolean,
    onCreate: () -> Unit,
    onRefresh: () -> Unit,
    onChooseFolder: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, "更多选项") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SortItems(sort, descending) { onSort(it) }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            DropdownMenuItem(text = { Text("新建文件夹") }, enabled = canCreate, onClick = { open = false; onCreate() },
                leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, null) })
            DropdownMenuItem(text = { Text("刷新") }, enabled = canRefresh, onClick = { open = false; onRefresh() },
                leadingIcon = { Icon(Icons.Rounded.Refresh, null) })
            DropdownMenuItem(text = { Text("切换文件夹") }, onClick = { open = false; onChooseFolder() },
                leadingIcon = { Icon(Icons.Rounded.FolderOpen, null) })
        }
    }
}

@Composable
private fun WelcomePane(split: Boolean, onChooseFolder: () -> Unit, onOpenExtensions: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        BrowserTitle(onOpenExtensions, Modifier.fillMaxWidth().height(60.dp).padding(start = 20.dp))
        CenteredScroll(Modifier.weight(1f).fillMaxWidth()) {
            if (split) {
                Row(Modifier.padding(32.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(56.dp)) {
                    FolderIllustration()
                    WelcomeText(onChooseFolder, Alignment.Start, Modifier.widthIn(max = 340.dp))
                }
            } else {
                Column(Modifier.padding(horizontal = 32.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    FolderIllustration()
                    Spacer(Modifier.height(36.dp))
                    WelcomeText(onChooseFolder, Alignment.CenterHorizontally, Modifier.widthIn(max = 360.dp))
                }
            }
        }
    }
}

@Composable
private fun WelcomeText(onChooseFolder: () -> Unit, alignment: Alignment.Horizontal, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val textAlign = if (alignment == Alignment.CenterHorizontally) TextAlign.Center else TextAlign.Start
    Column(modifier, horizontalAlignment = alignment) {
        Text("浏览本地文件", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text("选择一个文件夹，即可查看、搜索和打开其中的文件。", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, textAlign = textAlign)
        Spacer(Modifier.height(24.dp))
        Button(onClick = onChooseFolder, shape = themedShape(14.dp), modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 24.dp)) {
            Icon(Icons.Rounded.FolderOpen, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("选择文件夹")
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Shield, null, Modifier.size(14.dp), tint = colors.outline)
            Spacer(Modifier.width(6.dp))
            Text("只读取你授权的文件夹", style = MaterialTheme.typography.labelSmall, color = colors.outline)
        }
    }
}

/** Three file tiles fanned behind a folder; the folder drifts slowly. */
@Composable
private fun FolderIllustration() {
    val colors = MaterialTheme.colorScheme
    val drift by rememberInfiniteTransition(label = "welcome").animateFloat(
        0f, 1f, infiniteRepeatable(tween(2800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "drift",
    )
    Box(Modifier.size(width = 188.dp, height = 150.dp), contentAlignment = Alignment.Center) {
        FannedTile(FileKind.IMAGE, rotation = -14f, x = (-46).dp, y = (-10).dp)
        FannedTile(FileKind.VIDEO, rotation = 12f, x = 46.dp, y = (-14).dp)
        FannedTile(FileKind.AUDIO, rotation = 4f, x = 58.dp, y = 40.dp, size = 52.dp)
        Surface(
            Modifier.size(104.dp).graphicsLayer { translationY = (drift - 0.5f) * 10.dp.toPx() },
            shape = themedShape(28.dp), color = colors.primaryContainer, shadowElevation = 8.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Folder, null, Modifier.size(52.dp), tint = colors.onPrimaryContainer)
            }
        }
    }
}

@Composable
private fun FannedTile(kind: FileKind, rotation: Float, x: Dp, y: Dp, size: Dp = 76.dp) {
    val tint = kindColor(kind)
    Box(
        Modifier.offset(x, y).rotate(rotation).size(size).clip(themedShape(size * 0.28f))
            .background(MaterialTheme.colorScheme.surfaceContainer).background(tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(kind.icon, null, Modifier.size(size * 0.46f), tint = tint)
    }
}

@Composable
private fun StatusPane(
    icon: ImageVector,
    tint: Color,
    title: String,
    body: String,
    primary: Pair<String, () -> Unit>? = null,
    secondary: Pair<String, () -> Unit>? = null,
) {
    CenteredScroll(Modifier.fillMaxSize()) {
        Column(Modifier.padding(32.dp).widthIn(max = 340.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(64.dp).clip(themedShape(20.dp)).background(tint.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(30.dp), tint = tint)
            }
            Spacer(Modifier.height(18.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            if (primary != null || secondary != null) {
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    secondary?.let { (label, action) -> OutlinedButton(onClick = action, shape = themedShape(12.dp)) { Text(label) } }
                    primary?.let { (label, action) -> Button(onClick = action, shape = themedShape(12.dp)) { Text(label) } }
                }
            }
        }
    }
}

/** Centers [content] in the available height and scrolls once it no longer fits (short landscape screens). */
@Composable
private fun CenteredScroll(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    BoxWithConstraints(modifier) {
        Box(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
            contentAlignment = Alignment.Center, content = content,
        )
    }
}

@Composable
private fun SkeletonList() {
    val pulse by rememberInfiniteTransition(label = "skeleton").animateFloat(
        0.45f, 0.9f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse",
    )
    val block = MaterialTheme.colorScheme.surfaceVariant
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp).graphicsLayer { alpha = pulse }) {
        repeat(8) { index ->
            Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).clip(themedShape(13.dp)).background(block))
                Spacer(Modifier.width(14.dp))
                Column {
                    Box(Modifier.fillMaxWidth(if (index % 3 == 0) 0.62f else 0.45f).height(12.dp).clip(CircleShape).background(block))
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth(0.3f).height(9.dp).clip(CircleShape).background(block))
                }
            }
        }
    }
}

@Composable
private fun CreateFolderDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val submit = { if (name.isNotBlank()) onCreate(name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.CreateNewFolder, null) },
        title = { Text("新建文件夹") },
        text = {
            OutlinedTextField(
                value = name, onValueChange = { name = it }, singleLine = true, label = { Text("文件夹名称") },
                shape = themedShape(12.dp), modifier = Modifier.fillMaxWidth().focusRequester(focus),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { submit() }),
            )
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = submit) { Text("创建") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

internal enum class FileKind(val label: String, val icon: ImageVector, val day: Color, val night: Color) {
    FOLDER("文件夹", Icons.Rounded.Folder, Color.Unspecified, Color.Unspecified),
    VIDEO("视频", Icons.Rounded.Movie, Color(0xFFD5524B), Color(0xFFFF8F86)),
    IMAGE("图片", Icons.Rounded.Image, Color(0xFF2B9A69), Color(0xFF6FD3A2)),
    AUDIO("音频", Icons.Rounded.MusicNote, Color(0xFF8A57D6), Color(0xFFC6A6FF)),
    DOCUMENT("文档", Icons.Rounded.Description, Color(0xFF3574D4), Color(0xFF8DB6FF)),
    ARCHIVE("压缩包", Icons.Rounded.FolderZip, Color(0xFFBE7F12), Color(0xFFF2C46B)),
    APP("安装包", Icons.Rounded.Android, Color(0xFF12928F), Color(0xFF6ED8D6)),
    CODE("脚本", Icons.Rounded.Code, Color(0xFF586378), Color(0xFFAEB8CC)),
    OTHER("其他", Icons.AutoMirrored.Rounded.InsertDriveFile, Color.Unspecified, Color.Unspecified),
}

@Composable
@ReadOnlyComposable
private fun kindColor(kind: FileKind): Color {
    val scheme = MaterialTheme.colorScheme
    return when (kind) {
        FileKind.FOLDER -> scheme.primary
        FileKind.OTHER -> scheme.onSurfaceVariant
        else -> if (scheme.background.luminance() < 0.5f) kind.night else kind.day
    }
}

private val videoExtensions = setOf("mp4", "mkv", "avi", "mov", "flv", "wmv", "webm", "ts", "m2ts", "rmvb", "m4v", "3gp", "m3u8")
private val imageExtensions = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "svg", "avif")
private val audioExtensions = setOf("mp3", "flac", "aac", "m4a", "wav", "ogg", "opus", "ape", "wma")
private val archiveExtensions = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "koreplugin")
private val codeExtensions = setOf("py", "js", "mjs", "json", "xml", "html", "htm", "css", "sh", "lua", "yaml", "yml", "kt", "java", "m3u")
private val documentExtensions = setOf("txt", "md", "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "epub", "srt", "ass", "ssa", "vtt", "csv")

internal fun fileKind(file: BrowserFile): FileKind {
    if (file.directory) return FileKind.FOLDER
    val mime = file.mime.lowercase()
    val extension = file.name.substringAfterLast('.', "").lowercase()
    return when {
        extension in videoExtensions || mime.startsWith("video/") -> FileKind.VIDEO
        extension in imageExtensions || mime.startsWith("image/") -> FileKind.IMAGE
        extension in audioExtensions || mime.startsWith("audio/") -> FileKind.AUDIO
        extension == "apk" || mime == "application/vnd.android.package-archive" -> FileKind.APP
        extension in archiveExtensions || listOf("zip", "rar", "7z", "tar", "gzip").any { mime.contains(it) } -> FileKind.ARCHIVE
        extension in codeExtensions -> FileKind.CODE
        extension in documentExtensions || mime.startsWith("text/") || mime == "application/pdf" ||
            listOf("document", "msword", "sheet", "presentation").any { mime.contains(it) } -> FileKind.DOCUMENT
        else -> FileKind.OTHER
    }
}

private class KindShare(val kind: FileKind, val count: Int, val bytes: Long)

private class FolderStats(val folders: Int, val files: Int, val bytes: Long, val kinds: List<KindShare>) {
    fun summary(context: android.content.Context): String = buildList {
        add("$folders 个文件夹")
        add("$files 个文件")
        if (bytes > 0) add(Formatter.formatShortFileSize(context, bytes))
    }.joinToString("  ·  ")
}

private fun folderStats(entries: List<BrowserFile>): FolderStats {
    val files = entries.filterNot { it.directory }
    val kinds = files.groupBy(::fileKind).map { (kind, group) -> KindShare(kind, group.size, group.sumOf { it.size.coerceAtLeast(0) }) }
        .sortedWith(compareByDescending<KindShare> { it.bytes }.thenByDescending { it.count })
    return FolderStats(entries.size - files.size, files.size, files.sumOf { it.size.coerceAtLeast(0) }, kinds)
}

private fun arrange(entries: List<BrowserFile>, query: String, sort: SortMode, descending: Boolean): FileSections {
    val needle = query.trim()
    val matched = if (needle.isEmpty()) entries else entries.filter { it.name.contains(needle, ignoreCase = true) }
    val byName = Comparator<BrowserFile> { a, b -> String.CASE_INSENSITIVE_ORDER.compare(a.name, b.name) }
    val byField = when (sort) {
        SortMode.NAME -> byName
        SortMode.DATE -> compareBy<BrowserFile> { it.modified }.then(byName)
        SortMode.SIZE -> compareBy<BrowserFile> { it.size }.then(byName)
    }
    val order = if (descending) byField.reversed() else byField
    val (folders, files) = matched.partition { it.directory }
    return FileSections(folders.sortedWith(order), files.sortedWith(order))
}

private fun formatTime(millis: Long): String {
    val then = Calendar.getInstance().apply { timeInMillis = millis }
    val sameYear = then.get(Calendar.YEAR) == Calendar.getInstance().get(Calendar.YEAR)
    return DateFormat.format(if (sameYear) "MM/dd HH:mm" else "yyyy/MM/dd", Date(millis)).toString()
}
