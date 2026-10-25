package com.github.tvbox.osc.mobile.ui.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.ImageNotSupported
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ui.wallpaper.GradientDirection
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperHistoryItem
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperPresets
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperType
import java.io.File
import kotlinx.coroutines.launch

/**
 * 壁纸设置页（一比一移植 PeekPro WallpaperSettingView）：
 * 启用开关 / 壁纸库入口 / 历史壁纸 / 类型选择（本地·网络·渐变）/ 效果调整 / 文字颜色模式。
 * 本页无壁纸背景，固定主题色（PeekPro 同款约束）。
 */
@Composable
fun WallpaperSettingScreen(
    onBack: () -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by WallpaperStore.state.collectAsStateWithLifecycle()

    var showClearHistory by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<WallpaperHistoryItem?>(null) }
    var urlInput by remember(state.networkUrl) { mutableStateOf(state.networkUrl) }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = WallpaperStore.setLocalImage(context, uri)
                Toast.makeText(context, if (ok) "已设置壁纸" else "选择图片失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding(),
    ) {
        // 顶栏：返回 + 标题 + 重置
        Row(
            Modifier.fillMaxWidth().height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = scheme.onSurface)
            }
            Spacer(Modifier.width(4.dp))
            Text("壁纸设置", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = {
                WallpaperStore.resetToDefault()
                Toast.makeText(context, "已重置为默认设置", Toast.LENGTH_SHORT).show()
            }) { Text("重置", color = scheme.primary) }
            Spacer(Modifier.width(8.dp))
        }

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 4.dp)
                .navigationBarsPadding(),
        ) {
            // 启用开关
            SettingSectionCard {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(scheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Wallpaper, null, tint = scheme.primary, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("启用壁纸背景", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                        Spacer(Modifier.height(2.dp))
                        Text("为主要页面添加壁纸背景", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    }
                    Switch(checked = state.enabled, onCheckedChange = { WallpaperStore.setEnabled(it) })
                }
            }
            Spacer(Modifier.height(16.dp))

            // 壁纸库入口
            SettingSectionCard {
                Row(
                    Modifier
                        .clickable(onClick = onOpenLibrary)
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(scheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Wallpaper, null, tint = scheme.primary, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text("壁纸库", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "精选、AI 绘画、电脑壁纸等在线壁纸，点击即可设为背景",
                            fontSize = 12.sp,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            // 历史壁纸
            if (state.history.isNotEmpty()) {
                SettingSectionCard {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("历史壁纸", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { showClearHistory = true }) { Text("清空") }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            state.history.forEach { item ->
                                HistoryThumb(
                                    item = item,
                                    isCurrent = isCurrentWallpaper(state, item),
                                    onTap = {
                                        WallpaperStore.switchToHistoryItem(item)
                                        Toast.makeText(context, "已切换壁纸", Toast.LENGTH_SHORT).show()
                                    },
                                    onLongPress = { deleteTarget = item },
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            if (state.enabled) {
                // 壁纸类型
                SettingSectionCard {
                    Column(Modifier.padding(16.dp)) {
                        Text("壁纸类型", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                        Spacer(Modifier.height(12.dp))
                        Row {
                            WallpaperType.entries.forEachIndexed { index, type ->
                                if (index > 0) Spacer(Modifier.width(8.dp))
                                TypeChip(
                                    type = type,
                                    selected = state.type == type,
                                    modifier = Modifier.weight(1f),
                                    onClick = { WallpaperStore.setType(type) },
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))

                when (state.type) {
                    WallpaperType.LOCAL -> {
                        SettingSectionCard {
                            Column(Modifier.padding(16.dp)) {
                                Text("本地图片", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                                Spacer(Modifier.height(12.dp))
                                if (state.localPath.isNotEmpty()) {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(scheme.surfaceContainerHighest)
                                            .padding(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            Modifier
                                                .size(40.dp)
                                                .clip(RoundedCornerShape(4.dp)),
                                        ) {
                                            if (File(state.localPath).exists()) {
                                                AsyncImage(
                                                    model = File(state.localPath),
                                                    contentDescription = null,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            } else {
                                                Icon(
                                                    Icons.Rounded.ImageNotSupported, null,
                                                    tint = scheme.onSurfaceVariant,
                                                    modifier = Modifier.align(Alignment.Center),
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            state.localPath.substringAfterLast('/'),
                                            fontSize = 12.sp,
                                            color = scheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        IconButton(onClick = { WallpaperStore.resetLocalPath() }) {
                                            Icon(Icons.Rounded.Close, "清除", modifier = Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
                                        }
                                    }
                                    Spacer(Modifier.height(12.dp))
                                }
                                OutlinedButton(
                                    onClick = { pickImage.launch("image/*") },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(Icons.Rounded.AddPhotoAlternate, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (state.localPath.isEmpty()) "选择图片" else "更换图片")
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }

                    WallpaperType.NETWORK -> {
                        SettingSectionCard {
                            Column(Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("网络图片", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                                    Spacer(Modifier.weight(1f))
                                    if (state.isDownloading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = scheme.primary,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                if (state.cachedNetworkPath.isNotEmpty() && File(state.cachedNetworkPath).exists()) {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(scheme.surfaceContainerHighest)
                                            .padding(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        AsyncImage(
                                            model = File(state.cachedNetworkPath),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(RoundedCornerShape(4.dp)),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text("已缓存", fontSize = 12.sp, color = scheme.onSurface)
                                            Text(
                                                state.networkUrl,
                                                fontSize = 12.sp,
                                                color = scheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        IconButton(onClick = { urlInput = ""; WallpaperStore.resetNetworkUrl() }) {
                                            Icon(Icons.Rounded.Close, "清除", modifier = Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
                                        }
                                    }
                                    Spacer(Modifier.height(12.dp))
                                }
                                OutlinedTextField(
                                    value = urlInput,
                                    onValueChange = { urlInput = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    placeholder = { Text("输入图片URL", fontSize = 13.sp) },
                                    prefix = { Icon(Icons.Rounded.Link, null, modifier = Modifier.size(18.dp)) },
                                    suffix = {
                                        IconButton(onClick = {
                                            val url = urlInput.trim()
                                            if (url.isNotEmpty()) {
                                                scope.launch {
                                                    WallpaperStore.setNetworkUrl(context, url)
                                                    Toast.makeText(context, "已设置壁纸", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        }) {
                                            Icon(Icons.Rounded.Check, null, modifier = Modifier.size(20.dp))
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodySmall.copy(color = scheme.onSurface),
                                )
                                Spacer(Modifier.height(16.dp))
                                Text("预设壁纸", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    WallpaperPresets.networkWallpapers.forEach { preset ->
                                        val selected = state.networkUrl == preset.url
                                        Row(
                                            Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(
                                                    if (selected) scheme.primaryContainer
                                                    else scheme.surfaceContainerHighest,
                                                )
                                                .clickable {
                                                    scope.launch {
                                                        WallpaperStore.setNetworkUrl(context, preset.url, preset.name)
                                                        urlInput = preset.url
                                                        Toast.makeText(context, "已选择: ${preset.name}", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            if (selected) {
                                                Icon(
                                                    Icons.Rounded.Check, null,
                                                    tint = scheme.primary,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                                Spacer(Modifier.width(4.dp))
                                            }
                                            Text(preset.name, fontSize = 13.sp, color = scheme.onSurface)
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }

                    WallpaperType.GRADIENT -> {
                        SettingSectionCard {
                            Column(Modifier.padding(16.dp)) {
                                Text("渐变色", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                                Spacer(Modifier.height(12.dp))
                                Text("渐变方向", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    GradientDirection.entries.forEach { direction ->
                                        val selected = state.gradientDirection == direction
                                        Row(
                                            Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(
                                                    if (selected) scheme.secondaryContainer
                                                    else scheme.surfaceContainerHighest,
                                                )
                                                .clickable { WallpaperStore.setGradientDirection(direction) }
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                        ) {
                                            Text(
                                                direction.label,
                                                fontSize = 13.sp,
                                                color = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(16.dp))
                                Text("预设渐变", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    WallpaperPresets.gradients.forEach { preset ->
                                        val selected = state.gradientColors == preset.colors
                                        Box(
                                            Modifier
                                                .width(80.dp)
                                                .height(60.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(
                                                    Brush.linearGradient(
                                                        0f to preset.colors[0],
                                                        0.5f to preset.colors[1],
                                                        1f to preset.colors[2],
                                                    ),
                                                )
                                                .then(
                                                    if (selected) {
                                                        Modifier.border(3.dp, Color.White, RoundedCornerShape(12.dp))
                                                    } else Modifier,
                                                )
                                                .clickable {
                                                    WallpaperStore.setGradientColors(preset.colors)
                                                    Toast.makeText(context, "已选择: ${preset.name}", Toast.LENGTH_SHORT).show()
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                preset.name,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color.White,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                }

                // 效果调整
                SettingSectionCard {
                    Column(Modifier.padding(16.dp)) {
                        Text("效果调整", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                        Spacer(Modifier.height(16.dp))
                        SliderRow(
                            title = "壁纸不透明度",
                            value = state.opacity,
                            range = 0.1f..1.0f,
                            steps = 8,
                            label = "${(state.opacity * 100).toInt()}%",
                            onChange = { WallpaperStore.setOpacity(it) },
                        )
                        Spacer(Modifier.height(16.dp))
                        SliderRow(
                            title = "模糊程度",
                            value = state.blur,
                            range = 0f..30f,
                            steps = 29,
                            label = state.blur.toInt().toString(),
                            onChange = { WallpaperStore.setBlur(it) },
                        )
                        Spacer(Modifier.height(16.dp))
                        SliderRow(
                            title = "深色遮罩",
                            value = state.darkOverlay,
                            range = 0f..0.8f,
                            steps = 7,
                            label = "${(state.darkOverlay * 100).toInt()}%",
                            onChange = { WallpaperStore.setDarkOverlay(it) },
                        )
                        Spacer(Modifier.height(20.dp))
                        androidx.compose.material3.HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
                        Spacer(Modifier.height(12.dp))
                        Text("文字颜色模式", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextModeChip(
                                label = "浅色文字",
                                avatarBg = Color.Black.copy(alpha = 0.87f),
                                avatarFg = Color.White,
                                selected = state.textMode == 0,
                                onClick = { WallpaperStore.setTextMode(0) },
                            )
                            TextModeChip(
                                label = "深色文字",
                                avatarBg = Color(0xFFE0E0E0),
                                avatarFg = Color.Black.copy(alpha = 0.87f),
                                selected = state.textMode == 1,
                                onClick = { WallpaperStore.setTextMode(1) },
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (state.textMode == 0) "适合深色壁纸，文字和图标显示为白色"
                            else "适合浅色壁纸，文字和图标显示为黑色",
                            fontSize = 12.sp,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // 清空历史确认
    if (showClearHistory) {
        AlertDialog(
            onDismissRequest = { showClearHistory = false },
            containerColor = scheme.surface,
            title = { Text("清空历史", color = scheme.onSurface) },
            text = { Text("确定要清空所有历史壁纸吗？", color = scheme.onSurfaceVariant) },
            confirmButton = {
                TextButton(onClick = {
                    WallpaperStore.clearHistory()
                    showClearHistory = false
                    Toast.makeText(context, "已清空历史", Toast.LENGTH_SHORT).show()
                }) { Text("确定", color = scheme.primary) }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistory = false }) { Text("取消") }
            },
        )
    }

    // 删除单条历史确认
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = scheme.surface,
            title = { Text("删除壁纸", color = scheme.onSurface) },
            text = { Text("确定要删除\"${target.name ?: "壁纸"}\"吗？", color = scheme.onSurfaceVariant) },
            confirmButton = {
                TextButton(onClick = {
                    WallpaperStore.removeHistoryItem(target)
                    deleteTarget = null
                    Toast.makeText(context, "已删除", Toast.LENGTH_SHORT).show()
                }) { Text("删除", color = scheme.primary) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            },
        )
    }
}

/** 当前历史项是否是正在使用的壁纸（PeekPro _isCurrentWallpaper） */
private fun isCurrentWallpaper(
    state: com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperState,
    item: WallpaperHistoryItem,
): Boolean {
    if (!state.enabled) return false
    if (state.type != item.typeName) return false
    return when (item.typeName) {
        WallpaperType.LOCAL -> state.localPath == item.path
        WallpaperType.NETWORK -> state.cachedNetworkPath == item.path || state.networkUrl == item.originalUrl
        WallpaperType.GRADIENT -> false
    }
}

@Composable
private fun HistoryThumb(
    item: WallpaperHistoryItem,
    isCurrent: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .width(70.dp)
            .height(100.dp)
            .clip(RoundedCornerShape(10.dp))
            .then(
                if (isCurrent) {
                    Modifier
                        .border(3.dp, scheme.primary, RoundedCornerShape(10.dp))
                } else Modifier,
            )
            .pointerInput(item.id) {
                detectTapGestures(
                    onTap = { onTap() },
                    onLongPress = { onLongPress() },
                )
            },
    ) {
        when (item.typeName) {
            WallpaperType.GRADIENT -> Box(
                Modifier
                    .fillMaxSize()
                    .background(scheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Gradient, null, tint = scheme.onSurfaceVariant) }
            else -> {
                if (File(item.path).exists()) {
                    AsyncImage(
                        model = File(item.path),
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(scheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.ImageNotSupported, null, tint = scheme.onSurfaceVariant) }
                }
            }
        }
        // 名称条
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.54f))
                .padding(horizontal = 4.dp, vertical = 2.dp),
        ) {
            Text(
                item.name ?: "壁纸",
                color = Color.White,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.Center),
            )
        }
        // 选中标记
        if (isCurrent) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(16.dp)
                    .background(scheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(12.dp))
            }
        }
    }
}

/** 长按+点按手势 */

@Composable
private fun TypeChip(
    type: WallpaperType,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val icon = when (type) {
        WallpaperType.LOCAL -> Icons.Rounded.Folder
        WallpaperType.NETWORK -> Icons.Rounded.Cloud
        WallpaperType.GRADIENT -> Icons.Rounded.Gradient
    }
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) scheme.primaryContainer else scheme.surfaceContainerHighest)
            .then(
                if (selected) Modifier.border(2.dp, scheme.primary, RoundedCornerShape(12.dp))
                else Modifier,
            )
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            icon,
            null,
            tint = if (selected) scheme.primary else scheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.height(4.dp))
        Text(
            type.label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) scheme.primary else scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SliderRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    label: String,
    onChange: (Float) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 14.sp, color = scheme.onSurface, modifier = Modifier.weight(1f))
            Text(
                label,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = scheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(scheme.primaryContainer.copy(alpha = 0.7f))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
        )
    }
}

@Composable
private fun TextModeChip(
    label: String,
    avatarBg: Color,
    avatarFg: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) scheme.secondaryContainer else scheme.surfaceContainerHighest)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(16.dp)
                .background(avatarBg, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text("A", color = avatarFg, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            fontSize = 13.sp,
            color = if (selected) scheme.onSecondaryContainer else scheme.onSurface,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

/** 区块卡片（surfaceContainer 圆角 12，PeekPro Card elevation 0） */
@Composable
private fun SettingSectionCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(scheme.surfaceContainer),
        content = content,
    )
}
