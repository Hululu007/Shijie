package com.github.tvbox.osc.mobile.ui.library

import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.mobile.data.FavoriteItem
import com.github.tvbox.osc.mobile.data.HistoryItem
import com.github.tvbox.osc.mobile.data.LibraryViewModel
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel

private val SafeSpace = 12.dp
private val CardSpace = 8.dp
private val MdRadius = 12.dp
private const val CardMaxExtent = 144f

/**
 * 收藏页：一比一复刻 PeekPro T4FavoritePage。
 * 数据是 TV 端 Room 的 vodCollect 表（RoomDataManger）。
 */
@Composable
fun FavoriteScreen(
    vm: LibraryViewModel,
    onBack: () -> Unit,
    onOpenItem: (VodItem) -> Unit,
) {
    if (com.github.tvbox.osc.mobile.ui.theme.isModernUi()) {
        com.github.tvbox.osc.mobile.ui.modern.ModernFavoriteScreen(vm, onBack, onOpenItem)
        return
    }
    val state by vm.state.collectAsState()
    val scheme = MaterialTheme.colorScheme
    var confirmClear by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<FavoriteItem?>(null) }
    LaunchedEffect(Unit) { vm.loadFavorites() }

    Column(Modifier.fillMaxSize().background(scheme.background).horizontalSafePadding()) {
        LibraryTopBar(
            title = "我的收藏",
            showClear = state.favorites.isNotEmpty(),
            onBack = onBack,
            onClear = { confirmClear = true },
        )
        if (state.favorites.isEmpty()) {
            LibraryEmptyState(icon = Icons.Outlined.FavoriteBorder, text = "暂无收藏")
        } else {
            RecordGrid(
                bottomPadding = 108.dp,
                count = state.favorites.size,
            ) { index ->
                val item = state.favorites[index]
                RecordCard(
                    pic = item.pic,
                    name = item.name,
                    sourceName = item.sourceName,
                    secondLine = null,
                    progressText = null,
                    progressRatio = null,
                    timeText = formatRelativeTime(item.updateTime),
                    onOpen = { onOpenItem(item.vodItem) },
                    onLongPress = { deleteTarget = item },
                    onDelete = { deleteTarget = item },
                )
            }
        }
    }

    if (confirmClear) {
        ConfirmDialog(
            title = "确定清空所有收藏？",
            onDismiss = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                vm.clearFavorites()
            },
        )
    }
    deleteTarget?.let { target ->
        ConfirmDialog(
            title = "删除收藏",
            content = "确定要删除\"${target.name}\"吗？",
            onDismiss = { deleteTarget = null },
            onConfirm = {
                vm.deleteFavorite(target)
                deleteTarget = null
            },
        )
    }
}

/**
 * 历史页：一比一复刻 PeekPro T4HistoryPage。
 * 数据是 TV 端 Room 的 vodRecord 表（VodRecord.dataJson = VodInfo，带播放进度）。
 */
@Composable
fun HistoryScreen(
    vm: LibraryViewModel,
    onBack: () -> Unit,
    onOpenHistory: (VodItem, String?, Int) -> Unit,
) {
    if (com.github.tvbox.osc.mobile.ui.theme.isModernUi()) {
        com.github.tvbox.osc.mobile.ui.modern.ModernHistoryScreen(vm, onBack, onOpenHistory)
        return
    }
    val state by vm.state.collectAsState()
    val scheme = MaterialTheme.colorScheme
    var confirmClear by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<HistoryItem?>(null) }
    LaunchedEffect(Unit) { vm.loadHistory() }

    Column(Modifier.fillMaxSize().background(scheme.background).horizontalSafePadding()) {
        LibraryTopBar(
            title = "播放历史",
            showClear = state.history.isNotEmpty(),
            onBack = onBack,
            onClear = { confirmClear = true },
        )
        if (state.history.isEmpty()) {
            LibraryEmptyState(icon = Icons.Outlined.History, text = "暂无播放历史")
        } else {
            RecordGrid(
                bottomPadding = 108.dp,
                count = state.history.size,
            ) { index ->
                val item = state.history[index]
                RecordCard(
                    pic = item.vodInfo.pic.orEmpty(),
                    name = item.vodInfo.name.orEmpty(),
                    sourceName = item.sourceName,
                    secondLine = item.episodeName ?: item.vodInfo.note.orEmpty().ifEmpty { null },
                    progressText = if (item.hasProgress) {
                        "${formatDuration(item.vodInfo.playPosition / 1000)} / ${formatDuration(item.vodInfo.totalDuration / 1000)}"
                    } else null,
                    progressRatio = if (item.hasProgress) item.progressRatio else null,
                    timeText = formatRelativeTime(item.updateTime),
                    onOpen = { onOpenHistory(item.vodItem, item.vodInfo.playFlag, item.vodInfo.playIndex) },
                    onLongPress = null,
                    onDelete = { deleteTarget = item },
                )
            }
        }
    }

    if (confirmClear) {
        ConfirmDialog(
            title = "确定清空所有播放历史？",
            onDismiss = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                vm.clearHistory()
            },
        )
    }
    deleteTarget?.let { target ->
        ConfirmDialog(
            title = "确定删除这条播放历史？",
            onDismiss = { deleteTarget = null },
            onConfirm = {
                vm.deleteHistory(target)
                deleteTarget = null
            },
        )
    }
}

// ---- 共用组件 ----

/** PeekPro Scaffold AppBar：返回 + 标题 + 右侧清空按钮 */
@Composable
private fun LibraryTopBar(title: String, showClear: Boolean, onBack: () -> Unit, onClear: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .background(scheme.background)
            .statusBarsPadding()
            .height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回", tint = scheme.onSurface)
        }
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        if (showClear) {
            IconButton(onClick = onClear) {
                Icon(
                    Icons.Outlined.ClearAll,
                    contentDescription = "清空",
                    tint = scheme.onSurface,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
    }
}

@Composable
private fun LibraryEmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(64.dp))
            Spacer(Modifier.height(16.dp))
            Text(text, style = MaterialTheme.typography.titleMedium, color = scheme.onSurfaceVariant)
        }
    }
}

/** PeekPro MediaGridDelegate：ceil((可用宽-间距)/(最大宽+间距)) 列，图 0.75 + 50dp 文字区 */
@Composable
private fun RecordGrid(bottomPadding: androidx.compose.ui.unit.Dp, count: Int, item: @Composable (Int) -> Unit) {
    // 列数按网格实际宽度算（横屏让开挖孔后比屏宽窄）
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
    val density = LocalDensity.current
    val columns = with(density) {
        val available = maxWidth.toPx() - SafeSpace.toPx() * 2
        kotlin.math.ceil((available - CardSpace.toPx()) / (CardMaxExtent.dp.toPx() + CardSpace.toPx())).toInt().coerceAtLeast(1)
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        contentPadding = PaddingValues(start = SafeSpace, end = SafeSpace, top = 12.dp, bottom = bottomPadding),
        horizontalArrangement = Arrangement.spacedBy(CardSpace),
        verticalArrangement = Arrangement.spacedBy(CardSpace),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(count) { index -> item(index) }
    }
    }
}

/**
 * 记录卡（PeekPro 收藏/历史共用样式）：
 * 封面 0.75 + 左上站源名 + 右上删除圆钮 + 左下进度/时间 chip + 50dp 标题区
 */
@Composable
private fun RecordCard(
    pic: String,
    name: String,
    sourceName: String?,
    secondLine: String?,
    progressText: String?,
    progressRatio: Float?,
    timeText: String,
    onOpen: () -> Unit,
    onLongPress: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(MdRadius))
            .background(scheme.surfaceContainer)
            .combinedClickable(onClick = onOpen, onLongClick = onLongPress),
    ) {
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.75f),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(topStart = MdRadius, topEnd = MdRadius))
                        .background(scheme.surfaceVariant),
                ) {
                    if (pic.isNotEmpty()) {
                        AsyncImage(
                            model = rememberPicModel(pic),
                            contentDescription = name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            Icons.Outlined.LiveTv,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(32.dp).align(Alignment.Center),
                        )
                    }
                }
                // 站源名 - 左上角
                if (!sourceName.isNullOrEmpty()) {
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.Black.copy(alpha = 0.54f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            sourceName,
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                // 播放进度 + 时间 - 左下角
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(4.dp),
                ) {
                    if (progressText != null && progressRatio != null) {
                        Column(Modifier.padding(bottom = 4.dp)) {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color.Black.copy(alpha = 0.54f))
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                            ) {
                                Text(progressText, color = Color.White, fontSize = 10.sp)
                            }
                            Spacer(Modifier.height(2.dp))
                            // Material3 新 API：trackColor 取代 backgroundColor
                            LinearProgressIndicator(
                                progress = { progressRatio },
                                trackColor = Color.White.copy(alpha = 0.24f),
                                color = Color(0xFFFF5252),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                            )
                        }
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.Black.copy(alpha = 0.54f))
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                    ) {
                        Text(timeText, color = Color.White, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                // 删除按钮 - 右上角（32x32 黑底圆 + close 18）
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.54f))
                        .clickable(onClick = onDelete),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = "删除", tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
            // 标题区：50dp（4,5,0,3）
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .padding(start = 4.dp, top = 5.dp, bottom = 3.dp),
            ) {
                Column {
                    Text(
                        name,
                        letterSpacing = 0.3.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 14.sp,
                    )
                    if (!secondLine.isNullOrEmpty()) {
                        Spacer(Modifier.height(1.dp))
                        Text(
                            secondLine,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 12.sp,
                            color = scheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfirmDialog(title: String, content: String? = null, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    BaseThemeOverlay {
    val scheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = scheme.surface,
        title = { Text(title) },
        text = content?.let { { Text(it) } },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("确定", color = scheme.primary) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
    }
}

/** PeekPro _formatTime：X天前 / X小时前 / X分钟前 / 刚刚 */
internal fun formatRelativeTime(timeMillis: Long): String {
    val diff = System.currentTimeMillis() - timeMillis
    val days = diff / (24 * 3600_000L)
    val hours = diff / 3600_000L
    val minutes = diff / 60_000L
    return when {
        days > 0 -> "${days}天前"
        hours > 0 -> "${hours}小时前"
        minutes > 0 -> "${minutes}分钟前"
        else -> "刚刚"
    }
}

/** PeekPro _formatDuration：秒 -> HH:MM:SS 或 MM:SS */
internal fun formatDuration(seconds: Long): String {
    if (seconds < 0) return "00:00"
    val hours = seconds / 3600
    val mins = (seconds % 3600) / 60
    val secs = seconds % 60
    return if (hours > 0) {
        "%02d:%02d:%02d".format(hours, mins, secs)
    } else {
        "%02d:%02d".format(mins, secs)
    }
}
