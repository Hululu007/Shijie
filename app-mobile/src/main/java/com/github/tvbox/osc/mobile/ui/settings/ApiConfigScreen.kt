package com.github.tvbox.osc.mobile.ui.settings

import android.app.Activity
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Api
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.mobile.data.ApiConfigViewModel
import com.github.tvbox.osc.mobile.data.ApiLine
import com.github.tvbox.osc.mobile.data.ApiStatus
import kotlin.math.roundToInt
import com.github.tvbox.osc.mobile.node.NodeJsApiStore
import com.github.tvbox.osc.mobile.data.LocalScriptSourceStore
import com.github.tvbox.osc.mobile.ui.local.rememberLocalScriptMultiPicker
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ListItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField

/** 接口配置页，对应 T4ApiConfigPage */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun ApiConfigScreen(
    onBack: () -> Unit,
    onApplied: () -> Unit,
    vm: ApiConfigViewModel = viewModel(),
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val activity = context as Activity
    val clipboard = LocalClipboardManager.current
    var cacheSettings by remember { mutableStateOf<ApiLine?>(null) }
    var clearingCache by remember { mutableStateOf<ApiLine?>(null) }
    val lines by vm.lines.collectAsStateWithLifecycle()
    val activeUrl by vm.activeUrl.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()

    var editing by remember { mutableStateOf<ApiLine?>(null) }
    var showEdit by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<ApiLine?>(null) }
    var failMessage by remember { mutableStateOf<String?>(null) }
    var failedUrl by remember { mutableStateOf<String?>(null) }
    val nodeState by com.github.tvbox.osc.mobile.node.NodeJsSpiderService.state
        .collectAsStateWithLifecycle()

    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragDelta by remember { mutableFloatStateOf(0f) }
    var cardHeight by remember { mutableIntStateOf(0) }
    var showCustomSourceDialog by remember { mutableStateOf(false) }
    var showCustomSourcesDialog by remember { mutableStateOf(false) }

    val pickLocalScripts = rememberLocalScriptMultiPicker { uris ->
        vm.importLocalScripts(activity, uris) { count ->
            Toast.makeText(
                context,
                if (count > 0) "已批量导入 $count 个自定义站源" else "未找到可导入的 .py/.js 文件",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    LaunchedEffect(Unit) { vm.refresh() }

    LaunchedEffect(status) {
        val current = status
        if (current is ApiStatus.Fail) {
            failMessage = current.message
            vm.clearStatus()
        } else if (current is ApiStatus.Ok && current.message.isNotBlank()) {
            Toast.makeText(context, current.message, Toast.LENGTH_SHORT).show()
            vm.clearStatus()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(56.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.Rounded.ArrowBack,
                    contentDescription = "返回",
                    tint = scheme.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = "接口配置",
                fontSize = 20.sp,
                color = scheme.onSurface,
            )
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { showCustomSourceDialog = true }) {
                Icon(Icons.Rounded.Link, contentDescription = "添加自定义站源", tint = scheme.onSurface)
            }
            IconButton(onClick = pickLocalScripts) {
                Icon(
                    Icons.Rounded.FolderOpen,
                    contentDescription = "批量导入 py/js 站源",
                    tint = scheme.onSurface,
                )
            }
            IconButton(
                onClick = {
                    editing = null
                    showEdit = true
                },
            ) {
                Icon(
                    Icons.Rounded.Add,
                    contentDescription = "新增接口",
                    tint = scheme.onSurface,
                )
            }
        }

        if (lines.isEmpty()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(bottom = 60.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    Icons.Outlined.Api,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(64.dp),
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "暂无接口配置",
                    style = MaterialTheme.typography.titleLarge,
                    color = scheme.onSurface,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "点击右上角 + 号添加接口",
                    fontSize = 14.sp,
                    color = scheme.onSurfaceVariant,
                )
                Text(
                    text = "支持 T4 接口链接",
                    fontSize = 12.sp,
                    color = scheme.onSurfaceVariant,
                )
            }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                lines.forEachIndexed { index, line ->
                    val current = line.url == activeUrl
                    ApiConfigCard(
                        line = line,
                        current = current,
                        onSelect = {
                            failedUrl = line.url
                            vm.apply(line, activity) {
                                onApplied()
                                Toast.makeText(context, "已切换到\"${line.name}\"", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onEdit = {
                            if (LocalScriptSourceStore.isAggregate(line.url)) {
                                showCustomSourcesDialog = true
                            } else {
                                editing = line
                                showEdit = true
                            }
                        },
                        onCopy = {
                            clipboard.setText(AnnotatedString(line.url))
                            Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
                        },
                        onDelete = {
                            if (LocalScriptSourceStore.isAggregate(line.url)) {
                                vm.removeCustomSources(activity) {
                                    onApplied()
                                    Toast.makeText(context, "已清除自定义站源", Toast.LENGTH_SHORT).show()
                                }
                            } else {
                                deleting = line
                            }
                        },
                        onNodeCacheSettings = { cacheSettings = line },
                        modifier = Modifier
                            .zIndex(if (index == draggingIndex) 1f else 0f)
                            .graphicsLayer {
                                if (index == draggingIndex) translationY = dragDelta
                            }
                            .onSizeChanged { if (index == 0) cardHeight = it.height },
                        dragHandle = {
                            Icon(
                                Icons.Rounded.DragIndicator,
                                contentDescription = "拖动排序",
                                tint = scheme.outline,
                                modifier = Modifier
                                    .size(24.dp)
                                    .pointerInput(line.raw) {
                                        detectDragGestures(
                                            onDragStart = {
                                                draggingIndex = index
                                                dragDelta = 0f
                                            },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                dragDelta += amount.y
                                            },
                                            onDragEnd = {
                                                val steps = if (cardHeight > 0) {
                                                    (dragDelta / cardHeight).roundToInt()
                                                } else {
                                                    0
                                                }
                                                val target = (index + steps).coerceIn(0, lines.lastIndex)
                                                draggingIndex = -1
                                                dragDelta = 0f
                                                vm.move(index, target)
                                            },
                                            onDragCancel = {
                                                draggingIndex = -1
                                                dragDelta = 0f
                                            },
                                        )
                                    },
                            )
                        },
                    )
                }
            }
        }
    }

    if (showEdit) {
        ApiEditDialog(
            original = editing,
            onDismiss = { showEdit = false },
            onConfirm = { name, url ->
                val target = editing
                showEdit = false
                failedUrl = url
                vm.save(target, name, url, activity) {
                    onApplied()
                    Toast.makeText(
                        context,
                        if (target == null) "已添加接口" else "已更新接口",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            },
        )
    }

    if (showCustomSourceDialog) {
        CustomHttpSourceDialog(
            onDismiss = { showCustomSourceDialog = false },
            onConfirm = { name, key, url, type, ext, header ->
                showCustomSourceDialog = false
                vm.addCustomHttpSource(activity, name, key, url, type, ext, header) { ok ->
                    Toast.makeText(
                        context,
                        if (ok) "已添加自定义站源" else "自定义站源参数无效或已存在",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            },
        )
    }

    if (showCustomSourcesDialog) {
        CustomSourcesManagerDialog(
            onDismiss = { showCustomSourcesDialog = false },
            onUpdate = { record, done ->
                vm.updateCustomSource(activity, record) { ok -> done(ok) }
            },
            onDelete = { record, done ->
                vm.deleteCustomSource(activity, record.id) { ok -> done(ok) }
            },
        )
    }

    deleting?.let { line ->
        BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = scheme.surface,
            title = { Text("删除接口", color = scheme.onSurface) },
            text = { Text("确定要删除接口\"${line.name}\"吗？", color = scheme.onSurfaceVariant) },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleting = null
                        vm.remove(line, activity) {
                            onApplied()
                            Toast.makeText(context, "已删除接口", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) {
                    Text("删除", color = scheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("取消") }
            },
        )
        }
    }

    cacheSettings?.let { line ->
        val duration = NodeJsApiStore.cacheDurationMinutes(line.url)
        var pending by remember(line.url) { mutableIntStateOf(duration) }
        val options = remember {
            listOf(
                0 to "不缓存",
                5 to "5 分钟",
                15 to "15 分钟",
                30 to "30 分钟",
                60 to "1 小时",
                360 to "6 小时",
                1440 to "1 天",
            )
        }
        val sheetColor = if (scheme.background.luminance() < 0.5f) scheme.surface else Color.White
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val maxSheetHeight = (LocalConfiguration.current.screenHeightDp.dp * 0.5f) - 64.dp
        ModalBottomSheet(
            onDismissRequest = { cacheSettings = null },
            sheetState = sheetState,
            containerColor = sheetColor,
        ) {
            Column(Modifier.fillMaxWidth().heightIn(max = maxSheetHeight)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                    Text(
                        "Node.js 缓存",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "启动时复用 index.js 与远程 MD5 校验结果",
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                }
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp),
                ) {
                    options.chunked(4).forEach { row ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            row.forEach { (minutes, label) ->
                                val active = pending == minutes
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (active) scheme.primary else Color.Transparent)
                                        .border(
                                            1.dp,
                                            if (active) scheme.primary else scheme.outlineVariant.copy(alpha = 0.7f),
                                            RoundedCornerShape(10.dp),
                                        )
                                        .clickable { pending = minutes },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        label,
                                        fontSize = 13.sp,
                                        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                                        color = if (active) scheme.onPrimary else scheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(
                        nodeCacheHint(pending),
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = scheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            cacheSettings = null
                            clearingCache = line
                        },
                    ) {
                        Icon(Icons.Rounded.Delete, null, modifier = Modifier.size(16.dp), tint = scheme.error)
                        Spacer(Modifier.width(4.dp))
                        Text("清空缓存", fontSize = 13.sp, color = scheme.error)
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = {
                            NodeJsApiStore.setCacheDurationMinutes(line.url, pending)
                            cacheSettings = null
                            Toast.makeText(context, "Node.js 缓存设置已保存", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.height(42.dp).width(104.dp),
                    ) {
                        Text("完成", fontSize = 14.sp)
                    }
                }
            }
        }
    }
    clearingCache?.let { line ->
        AlertDialog(
            onDismissRequest = { clearingCache = null },
            title = { Text("清空 Node.js 缓存？") },
            text = { Text("将删除当前接口缓存目录内的全部文件，包括接口自行保存的 JSON 数据。此操作不可恢复。") },
            confirmButton = { TextButton(onClick = {
                clearingCache = null
                vm.clearNodeCache(line, activity, onFailed = {
                    Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
                }) {
                    Toast.makeText(context, "已清空当前接口缓存", Toast.LENGTH_SHORT).show()
                }
            }) { Text("清空", color = scheme.error) } },
            dismissButton = { TextButton(onClick = { clearingCache = null }) { Text("取消") } },
        )
    }
    if (status is ApiStatus.Loading) {
        val loading = status as ApiStatus.Loading
        val nodeStep = nodeState.step
        val stepText = if (
            (nodeState.phase == com.github.tvbox.osc.mobile.node.NodePhase.Preparing ||
                nodeState.phase == com.github.tvbox.osc.mobile.node.NodePhase.Starting) &&
            nodeStep.isNotBlank()
        ) nodeStep else loading.step
        com.github.tvbox.osc.mobile.ui.node.NodeLoadingDialog(stepText)
    }

    failMessage?.let { message ->
        BaseThemeOverlay {
            val scheme = MaterialTheme.colorScheme
            AlertDialog(
                onDismissRequest = {
                    failMessage = null
                    vm.refresh()
                },
                containerColor = scheme.surface,
                title = { Text("切换失败", color = scheme.onSurface) },
                text = {
                    Column(
                        Modifier
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text(message, color = scheme.onSurfaceVariant, fontSize = 13.sp)
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val target = lines.firstOrNull { it.url == (failedUrl ?: activeUrl) }
                            failMessage = null
                            if (target != null) {
                                vm.apply(target, activity, force = true) {
                                    onApplied()
                                    Toast.makeText(context, "已切换到\"${target.name}\"", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                    ) {
                        Text("重试", color = scheme.primary)
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        failMessage = null
                        vm.refresh()
                    }) { Text("关闭") }
                },
            )
        }
    }
}

@Composable
private fun ApiConfigCard(
    line: ApiLine,
    current: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onNodeCacheSettings: () -> Unit,
    modifier: Modifier = Modifier,
    dragHandle: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
        color = scheme.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
        shadowElevation = 1.dp,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onSelect)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (current) scheme.primary else scheme.surfaceVariant)
                    .border(
                        width = 2.dp,
                        color = if (current) scheme.primary else scheme.outline,
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (current) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = null,
                        tint = scheme.onPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Box(Modifier.padding(4.dp)) { dragHandle() }
            Spacer(Modifier.width(16.dp))
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = line.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (current) scheme.primary else scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (current) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(scheme.primaryContainer)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "当前使用",
                            fontSize = 12.sp,
                            color = scheme.onPrimaryContainer,
                        )
                    }
                }
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(
                        Icons.Rounded.MoreVert,
                        contentDescription = "更多操作",
                        tint = scheme.onSurfaceVariant,
                    )
                }
                DropdownMenu(
                    expanded = menu,
                    onDismissRequest = { menu = false },
                    containerColor = scheme.surfaceContainerHigh,
                ) {
                    if (line.isNode) DropdownMenuItem(
                        text = { Text("Node.js 缓存设置", color = scheme.onSurface) },
                        leadingIcon = { Icon(Icons.Rounded.Cached, null, tint = scheme.onSurfaceVariant) },
                        onClick = { menu = false; onNodeCacheSettings() },
                    )
                    DropdownMenuItem(
                        text = { Text("编辑", color = scheme.onSurface) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Edit, contentDescription = null, tint = scheme.onSurfaceVariant)
                        },
                        onClick = {
                            menu = false
                            onEdit()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("复制链接", color = scheme.onSurface) },
                        leadingIcon = {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = scheme.onSurfaceVariant)
                        },
                        onClick = {
                            menu = false
                            onCopy()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("删除", color = Color(0xFFE5534B)) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Delete, contentDescription = null, tint = Color(0xFFE5534B))
                        },
                        onClick = {
                            menu = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

private fun nodeCacheHint(minutes: Int): String = when (minutes) {
    0 -> "每次启动都会检查远程 MD5，最稳，但启动稍慢。"
    5 -> "5 分钟内复用本地缓存，重启较快。"
    15 -> "推荐：启动快，15 分钟后重新校验远程 MD5。"
    30 -> "30 分钟内复用本地缓存，兼顾启动速度和更新。"
    60 -> "1 小时内复用，启动很快，接口更新最多延迟 1 小时。"
    360 -> "6 小时内复用，启动最快，接口更新可能延迟。"
    else -> "1 天内复用，启动最快，接口更新可能延迟 1 天。"
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun CustomSourcesManagerDialog(
    onDismiss: () -> Unit,
    onUpdate: (LocalScriptSourceStore.Record, (Boolean) -> Unit) -> Unit,
    onDelete: (LocalScriptSourceStore.Record, (Boolean) -> Unit) -> Unit,
) {
    var records by remember { mutableStateOf(LocalScriptSourceStore.records()) }
    var editing by remember { mutableStateOf<LocalScriptSourceStore.Record?>(null) }
    var deleting by remember { mutableStateOf<LocalScriptSourceStore.Record?>(null) }
    val context = LocalContext.current

    BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
        val sheetColor = if (scheme.background.luminance() < 0.5f) scheme.surface else Color.White
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val maxSheetHeight = (LocalConfiguration.current.screenHeightDp.dp * 0.85f)
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState,
            containerColor = sheetColor,
            // 默认 insets 会随面板位置增减顶部留白，高面板回弹时高度与锚点互相触发导致无限跳动
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        ) {
            Column(Modifier.fillMaxWidth().heightIn(max = maxSheetHeight)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "自定义站源",
                            fontSize = 19.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface,
                        )
                        Spacer(Modifier.width(8.dp))
                        if (records.isNotEmpty()) {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(scheme.primaryContainer)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    "${records.size}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = scheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("点击卡片右侧按钮编辑或删除", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    Spacer(Modifier.height(16.dp))
                }
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (records.isEmpty()) {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 40.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                Icons.Outlined.Api,
                                null,
                                tint = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(48.dp),
                            )
                            Spacer(Modifier.height(12.dp))
                            Text("暂无已添加的自定义站源", fontSize = 14.sp, color = scheme.onSurfaceVariant)
                        }
                    } else {
                        records.forEach { record ->
                            CustomSourceRow(
                                record = record,
                                onEdit = { editing = record },
                                onDelete = { deleting = record },
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.height(46.dp).width(120.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("完成", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }

        editing?.let { record ->
            CustomSourceEditDialog(
                record = record,
                onDismiss = { editing = null },
                onConfirm = { updated ->
                    onUpdate(updated) { ok ->
                        if (ok) {
                            records = LocalScriptSourceStore.records()
                            editing = null
                            Toast.makeText(context, "已更新自定义站源", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "保存失败，key 可能与其他站源重复", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
            )
        }

        deleting?.let { record ->
            AlertDialog(
                onDismissRequest = { deleting = null },
                containerColor = scheme.surface,
                title = { Text("删除自定义站源", color = scheme.onSurface) },
                text = { Text("确定删除“${record.name}”吗？", color = scheme.onSurfaceVariant) },
                confirmButton = {
                    TextButton(onClick = {
                        onDelete(record) { ok ->
                            deleting = null
                            if (ok) {
                                records = LocalScriptSourceStore.records()
                                Toast.makeText(context, "已删除自定义站源", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }) { Text("删除", color = scheme.error) }
                },
                dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } },
            )
        }
    }
}

/** 自定义站源列表中的单条卡片。 */
@Composable
private fun CustomSourceRow(
    record: LocalScriptSourceStore.Record,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val isHttp = record.path.isBlank()
    val badge = when {
        !isHttp && record.type.equals("py", ignoreCase = true) -> "PY"
        !isHttp -> "JS"
        else -> "T${record.siteType ?: 4}"
    }
    Surface(
        color = scheme.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(scheme.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    badge,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.primary,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    record.name,
                    color = scheme.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "key · ${record.key}",
                    color = scheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (isHttp) record.apiUrl.orEmpty() else record.path,
                    color = scheme.onSurfaceVariant.copy(alpha = 0.8f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!record.ext.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "ext · ${record.ext}",
                        color = scheme.primary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onEdit, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Rounded.Edit, "编辑", tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Rounded.Delete, "删除", tint = scheme.error, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun CustomSourceEditDialog(
    record: LocalScriptSourceStore.Record,
    onDismiss: () -> Unit,
    onConfirm: (LocalScriptSourceStore.Record) -> Unit,
) {
    val context = LocalContext.current
    var name by remember(record.id) { mutableStateOf(record.name) }
    var key by remember(record.id) { mutableStateOf(record.key) }
    var api by remember(record.id) { mutableStateOf(record.apiUrl.orEmpty()) }
    var ext by remember(record.id) { mutableStateOf(record.ext.orEmpty()) }
    var header by remember(record.id) { mutableStateOf(record.header.orEmpty()) }
    var type by remember(record.id) { mutableIntStateOf(record.siteType ?: 4) }
    val isHttp = record.path.isBlank()

    SourceFormSheet(
        title = "编辑自定义站源",
        subtitle = if (isHttp) "修改接口地址与扩展参数" else "本地脚本仅可修改名称与参数",
        confirmLabel = "保存",
        onDismiss = onDismiss,
        onConfirm = {
            if (name.isBlank() || key.isBlank() || (isHttp && api.isBlank())) {
                Toast.makeText(context, "名称、key 和接口地址不能为空", Toast.LENGTH_SHORT).show()
            } else {
                onConfirm(
                    record.copy(
                        name = name.trim(),
                        key = key.trim(),
                        apiUrl = if (isHttp) api.trim() else null,
                        siteType = if (isHttp) type else record.siteType,
                        ext = ext.trim().takeIf { it.isNotBlank() },
                        header = header.trim().takeIf { it.isNotBlank() },
                    ),
                )
            }
        },
    ) {
        SourceField(
            label = "源名称",
            icon = Icons.Rounded.Dns,
            value = name,
            onValueChange = { name = it },
            placeholder = "给站源起一个名字",
        )
        SourceField(
            label = "源 key",
            icon = Icons.Rounded.Key,
            value = key,
            onValueChange = { key = it },
            placeholder = "唯一标识，不可与其它站源重复",
        )
        SourceField(
            label = if (isHttp) "站源 API" else "脚本文件",
            icon = Icons.Rounded.Link,
            value = if (isHttp) api else record.path,
            onValueChange = { if (isHttp) api = it },
            placeholder = "https://...",
            readOnly = !isHttp,
            singleLine = isHttp,
            minLines = if (isHttp) 1 else 2,
            maxLines = 3,
        )
        if (isHttp) {
            SourceTypeSelector(selected = type, onSelect = { type = it })
        }
        SourceField(
            label = "ext 扩展参数",
            icon = Icons.Rounded.Tune,
            value = ext,
            onValueChange = { ext = it },
            placeholder = "可填 JSON 或文本参数",
            singleLine = false,
            minLines = 2,
            maxLines = 4,
            optional = true,
        )
        SourceField(
            label = "header 请求头",
            icon = Icons.Outlined.Api,
            value = header,
            onValueChange = { header = it },
            placeholder = "{\"User-Agent\":\"...\"}",
            singleLine = false,
            minLines = 2,
            maxLines = 4,
            optional = true,
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun CustomHttpSourceDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String, String, Int, String?, String?) -> Unit,
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var type by remember { mutableIntStateOf(4) }
    var ext by remember { mutableStateOf("") }
    var header by remember { mutableStateOf("") }

    SourceFormSheet(
        title = "添加自定义站源",
        subtitle = "填写一个 HTTP 接口地址，支持 T0 / T1 / T4",
        confirmLabel = "添加",
        onDismiss = onDismiss,
        onConfirm = {
            if (name.isBlank() || key.isBlank() || url.isBlank()) {
                Toast.makeText(context, "请填写名称、key 和接口地址", Toast.LENGTH_SHORT).show()
            } else {
                onConfirm(
                    name.trim(),
                    key.trim(),
                    url.trim(),
                    type,
                    ext.trim().takeIf { it.isNotBlank() },
                    header.trim().takeIf { it.isNotBlank() },
                )
            }
        },
    ) {
        SourceField(
            label = "源名称",
            icon = Icons.Rounded.Dns,
            value = name,
            onValueChange = { name = it },
            placeholder = "给站源起一个名字",
        )
        SourceField(
            label = "源 key",
            icon = Icons.Rounded.Key,
            value = key,
            onValueChange = { key = it },
            placeholder = "唯一标识，不可与其它站源重复",
        )
        SourceField(
            label = "站源 API",
            icon = Icons.Rounded.Link,
            value = url,
            onValueChange = { url = it },
            placeholder = "https://...",
        )
        SourceTypeSelector(selected = type, onSelect = { type = it })
        SourceField(
            label = "ext 扩展参数",
            icon = Icons.Rounded.Tune,
            value = ext,
            onValueChange = { ext = it },
            placeholder = "可填 JSON 或文本参数",
            singleLine = false,
            minLines = 2,
            maxLines = 4,
            optional = true,
        )
        SourceField(
            label = "header 请求头",
            icon = Icons.Outlined.Api,
            value = header,
            onValueChange = { header = it },
            placeholder = "{\"User-Agent\":\"...\"}",
            singleLine = false,
            minLines = 2,
            maxLines = 4,
            optional = true,
        )
    }
}

/** 自定义站源表单的底部弹出容器：标题、可滚动内容、固定底部操作栏。 */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun SourceFormSheet(
    title: String,
    subtitle: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    content: @Composable () -> Unit,
) {
    BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
        val sheetColor = if (scheme.background.luminance() < 0.5f) scheme.surface else Color.White
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val maxSheetHeight = (LocalConfiguration.current.screenHeightDp.dp * 0.85f)
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState,
            containerColor = sheetColor,
            // 默认 insets 会随面板位置增减顶部留白，高面板回弹时高度与锚点互相触发导致无限跳动
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        ) {
            Column(Modifier.fillMaxWidth().heightIn(max = maxSheetHeight)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                    Text(
                        title,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(subtitle, fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    Spacer(Modifier.height(16.dp))
                }
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    content()
                    Spacer(Modifier.height(4.dp))
                }
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f).height(46.dp),
                    ) {
                        Text("取消", fontSize = 14.sp, color = scheme.onSurfaceVariant)
                    }
                    Button(
                        onClick = onConfirm,
                        modifier = Modifier.weight(1f).height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(confirmLabel, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/** 带区段标签与图标的输入框。 */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun SourceField(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    readOnly: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = 1,
    optional: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = scheme.primary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = scheme.onSurface)
            if (optional) {
                Spacer(Modifier.width(6.dp))
                Text("可选", fontSize = 11.sp, color = scheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = { Text(placeholder, fontSize = 13.sp, color = scheme.onSurfaceVariant.copy(alpha = 0.6f)) },
            readOnly = readOnly,
            singleLine = singleLine,
            minLines = minLines,
            maxLines = maxLines,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 站源类型选择器：T0 / T1 / T4。 */
@Composable
private fun SourceTypeSelector(selected: Int, onSelect: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Api, null, tint = scheme.primary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("站源类型", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = scheme.onSurface)
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                Triple(0, "T0", "XML"),
                Triple(1, "T1", "JSON"),
                Triple(4, "T4", "HTTP"),
            ).forEach { (value, title, desc) ->
                val active = selected == value
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) scheme.primary else scheme.surfaceVariant.copy(alpha = 0.4f))
                        .border(
                            1.dp,
                            if (active) scheme.primary else scheme.outlineVariant.copy(alpha = 0.7f),
                            RoundedCornerShape(12.dp),
                        )
                        .clickable { onSelect(value) }
                        .padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (active) scheme.onPrimary else scheme.onSurface,
                    )
                    Text(
                        desc,
                        fontSize = 11.sp,
                        color = if (active) scheme.onPrimary.copy(alpha = 0.8f) else scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
