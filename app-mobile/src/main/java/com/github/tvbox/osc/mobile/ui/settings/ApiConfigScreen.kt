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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.mobile.data.ApiConfigViewModel
import com.github.tvbox.osc.mobile.data.ApiLine
import com.github.tvbox.osc.mobile.data.ApiStatus
import kotlin.math.roundToInt

/** 接口配置页，对应 T4ApiConfigPage */
@Composable
fun ApiConfigScreen(
    onBack: () -> Unit,
    onApplied: () -> Unit,
    vm: ApiConfigViewModel = viewModel(),
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val activity = context as Activity
    val clipboard = LocalClipboardManager.current
    val lines by vm.lines.collectAsStateWithLifecycle()
    val activeUrl by vm.activeUrl.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()

    var editing by remember { mutableStateOf<ApiLine?>(null) }
    var showEdit by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<ApiLine?>(null) }

    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragDelta by remember { mutableFloatStateOf(0f) }
    var cardHeight by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) { vm.refresh() }

    LaunchedEffect(status) {
        if (status is ApiStatus.Fail) {
            Toast.makeText(context, (status as ApiStatus.Fail).message, Toast.LENGTH_SHORT).show()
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
                            vm.apply(line, activity) {
                                onApplied()
                                Toast.makeText(context, "已切换到\"${line.name}\"", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onEdit = {
                            editing = line
                            showEdit = true
                        },
                        onCopy = {
                            clipboard.setText(AnnotatedString(line.url))
                            Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
                        },
                        onDelete = { deleting = line },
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

    if (status is ApiStatus.Loading) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        ) {
            Surface(color = scheme.surface, shape = RoundedCornerShape(12.dp)) {
                Row(
                    Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        color = scheme.primary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("正在切换接口...", color = scheme.onSurface, fontSize = 14.sp)
                }
            }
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
