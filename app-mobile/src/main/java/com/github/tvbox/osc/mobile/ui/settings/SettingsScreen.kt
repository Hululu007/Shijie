package com.github.tvbox.osc.mobile.ui.settings

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Theaters
import androidx.compose.material.icons.rounded.Recommend
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.mobile.ui.theme.ThemeState
import com.github.tvbox.osc.mobile.ui.wallpaper.hasValidWallpaper
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 设置页，对应 T4MyPage：卡片列表，图标方块 + 标题 + 副标题 + 箭头 */
@Composable
fun SettingsScreen(
    onEditApi: () -> Unit,
    onLiveConfig: () -> Unit = {},
    onAbout: () -> Unit,
    onTmdbConfig: () -> Unit = {},
    onAdvancedConfig: () -> Unit = {},
    onRecommendSetting: () -> Unit = {},
    onWallpaperSetting: () -> Unit = {},
    onShortDramaSources: () -> Unit = {},
    onThemeSetting: () -> Unit = {},
    onDanmakuStyleSetting: () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val themeConfig by ThemeState.config.collectAsStateWithLifecycle()
    // 从弹幕外观页返回时设置页重新组合，读一次当前快照版本刷新副标题
    val danmakuStyleVersion = com.github.tvbox.osc.player.danmu.DanmuStyle.current().version
    val wallpaperState by com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore.state
        .collectAsStateWithLifecycle()
    var cacheSize by remember { mutableStateOf<String?>(null) }
    var showClearCache by remember { mutableStateOf(false) }
    var showDisclaimer by remember { mutableStateOf(false) }
    val tmdbConfigured = remember { com.github.tvbox.osc.mobile.tmdb.TmdbApi.isConfigured }

    LaunchedEffect(Unit) {
        cacheSize = withContext(Dispatchers.IO) { formatSize(dirSize(context.cacheDir)) }
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 24.dp, end = 16.dp, bottom = 132.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
    ) {
        SettingCard(
            icon = Icons.Rounded.Link,
            title = "接口配置",
            subtitle = "管理接口链接和线路名称",
            onClick = onEditApi,
        )
        Spacer(Modifier.height(12.dp))
        SettingCard(
            icon = Icons.Rounded.LiveTv,
            title = "直播配置",
            subtitle = "添加直播接口、频道分组和线路",
            onClick = onLiveConfig,
        )
        Spacer(Modifier.height(12.dp))
        SettingCard(
            icon = Icons.Rounded.Theaters,
            title = "TMDB 配置",
            subtitle = if (tmdbConfigured) "已配置" else "未配置",
            onClick = onTmdbConfig,
        )
        Spacer(Modifier.height(12.dp))
        SettingCard(
            icon = Icons.Rounded.Tune,
            title = "高级配置",
            subtitle = advancedSubtitle(),
            onClick = onAdvancedConfig,
        )
        Spacer(Modifier.height(12.dp))
        SettingCard(
            icon = Icons.Rounded.Recommend,
            title = "追剧推荐设置",
            subtitle = if (com.github.tvbox.osc.mobile.ui.settings.RecommendStore.enabled) "已启用，底部导航显示推荐页" else "启用剧集推荐与展示设置",
            onClick = onRecommendSetting,
        )
        Spacer(Modifier.height(12.dp))
        SettingCard(
            icon = Icons.Rounded.Theaters,
            title = "短剧源归类",
            subtitle = "自动识别短剧源，也可手动加入当前接口的站源",
            onClick = onShortDramaSources,
        )
        Spacer(Modifier.height(12.dp))
        SettingCard(
            icon = Icons.Rounded.Storage,
            title = "缓存大小",
            subtitle = cacheSize ?: "计算中...",
            onClick = {
                val size = cacheSize
                if (size == null || size == "0B") {
                    Toast.makeText(context, "缓存已清空", Toast.LENGTH_SHORT).show()
                } else {
                    showClearCache = true
                }
            },
        )
        Spacer(Modifier.height(12.dp))
        SettingCard(
            icon = Icons.Rounded.Palette,
            title = "主题与外观",
            subtitle = themeSubtitle(themeConfig),
            onClick = onThemeSetting,
        )
        Spacer(Modifier.height(12.dp))
        SettingCard(
            icon = Icons.Rounded.Subtitles,
            title = "弹幕外观",
            subtitle = remember(danmakuStyleVersion) { com.github.tvbox.osc.mobile.ui.danmaku.danmakuStyleSubtitle() },
            onClick = onDanmakuStyleSetting,
        )
        Spacer(Modifier.height(12.dp))
        // 壁纸背景大入口（PeekPro 外观与个性化 → 壁纸背景）
        SettingCard(
            icon = Icons.Rounded.Wallpaper,
            title = "壁纸背景",
            subtitle = wallpaperSubtitle(wallpaperState),
            onClick = onWallpaperSetting,
        )
        Spacer(Modifier.height(12.dp))
        SettingCard(
            icon = Icons.Rounded.Gavel,
            title = "免责声明",
            subtitle = "使用前请阅读完整条款",
            onClick = { showDisclaimer = true },
        )
        Spacer(Modifier.height(24.dp))
        SettingCard(
            icon = Icons.Rounded.Info,
            title = "关于 Koreplay",
            subtitle = "版本 v${versionName(context)}",
            onClick = onAbout,
        )
    }

    if (showClearCache) {
        BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { showClearCache = false },
            containerColor = scheme.surface,
            title = { Text("清除缓存", color = scheme.onSurface) },
            text = { Text("该操作将清除图片及网络请求缓存数据，确认清除？", color = scheme.onSurfaceVariant) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearCache = false
                        with(context.cacheDir.listFiles().orEmpty()) {
                            forEach { it.deleteRecursively() }
                        }
                        context.externalCacheDir?.listFiles()?.forEach { it.deleteRecursively() }
                        cacheSize = "0B"
                        Toast.makeText(context, "已清除缓存", Toast.LENGTH_SHORT).show()
                    },
                ) {
                    Text("清除", color = scheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearCache = false }) { Text("取消") }
            },
        )
        }
    }

    if (showDisclaimer) {
        BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { showDisclaimer = false },
            containerColor = scheme.surface,
            title = { Text(Disclaimer.TITLE, color = scheme.onSurface) },
            text = {
                Column(
                    Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = Disclaimer.LEAD,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurface,
                    )
                    Spacer(Modifier.height(10.dp))
                    Disclaimer.clauses.forEachIndexed { index, (head, body) ->
                        Text(
                            text = "${index + 1}. $head",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = body,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = scheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                    Text(
                        text = Disclaimer.FOOTER,
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showDisclaimer = false }) { Text("我知道了") }
            },
        )
        }
    }
}

@Composable
private fun SettingCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    trailing: @Composable (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    // 壁纸模式下卡片透明 + 深浅描边（PeekPro getCardDecoration）
    val border = com.github.tvbox.osc.mobile.ui.wallpaper.wallpaperCardBorder()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainer)
            .border(1.dp, border, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.primaryContainer.copy(alpha = 0.5f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        } else {
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = scheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/** 壁纸入口副标题（PeekPro _buildWallpaperSubtitle）：已启用 · 类型 / 未启用 */
private fun wallpaperSubtitle(
    state: com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperState,
): String =
    if (state.enabled && state.hasValidWallpaper) "已启用 · ${state.type.label}" else "未启用"

private fun versionName(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
}.getOrDefault("")

/** 高级配置副标题：列出已配置的服务 */
private fun advancedSubtitle(): String {
    val configured = buildList {
        if (ServiceConfig.danmakuShellAvailable) add("壳子弹幕")
        if (ServiceConfig.zhuijuAvailable) add("追更日历")
        if (ServiceConfig.doubanReviewAvailable) add("豆瓣剧评")
    }
    return if (configured.isEmpty()) "追更/剧评/壳子弹幕服务地址" else "已配置：${configured.joinToString("、")}"
}

private fun dirSize(dir: File): Long =
    if (!dir.exists()) 0L else dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

private fun formatSize(bytes: Long): String {
    if (bytes <= 0L) return "0B"
    val units = arrayOf("B", "KB", "MB", "GB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    return if (index == 0) "${value.toInt()}B" else "%.1f%s".format(value, units[index])
}
