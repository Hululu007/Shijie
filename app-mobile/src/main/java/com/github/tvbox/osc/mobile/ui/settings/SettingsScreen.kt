package com.github.tvbox.osc.mobile.ui.settings

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import com.github.tvbox.osc.mobile.ui.adaptive.tabContentPadding
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.VideoLibrary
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Recommend
import androidx.compose.material.icons.rounded.SmartDisplay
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.mobile.ui.theme.ThemeState
import com.github.tvbox.osc.mobile.ui.wallpaper.hasValidWallpaper
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 设置页：大标题 + 分组列表（内容源 / 播放 / 个性化 / 服务与存储 / 其他） */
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
    onPlaybackSetting: () -> Unit = {},
    onChangelog: () -> Unit = {},
    onCacheCleared: () -> Unit = {},
    onPluginManager: () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val themeConfig by ThemeState.config.collectAsStateWithLifecycle()
    // 从弹幕外观页返回时设置页重新组合，读一次当前快照版本刷新副标题
    val danmakuStyleVersion = com.github.tvbox.osc.player.danmu.DanmuStyle.current().version
    val wallpaperState by com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore.state
        .collectAsStateWithLifecycle()
    var cacheSize by remember { mutableStateOf<String?>(null) }
    var showClearCache by remember { mutableStateOf(false) }
    var showDisclaimer by remember { mutableStateOf(false) }
    val tmdbConfigured = remember { com.github.tvbox.osc.mobile.tmdb.TmdbApi.isConfigured }
    var installedPluginCount by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(Unit) {
        cacheSize = withContext(Dispatchers.IO) { formatSize(dirSize(context.cacheDir)) }
        installedPluginCount = withContext(Dispatchers.IO) {
            com.github.tvbox.osc.mobile.plugins.PluginPackageInstaller.installedPlugins(context).size
        }
    }

    val advancedCount = listOf(
        ServiceConfig.danmakuShellAvailable,
        ServiceConfig.zhuijuAvailable,
        ServiceConfig.doubanReviewAvailable,
    ).count { it }

    val layout = com.github.tvbox.osc.mobile.ui.adaptive.windowLayout()
    // 宽屏（横屏/平板/折叠屏展开）分组排成左右两栏，竖屏保持单列
    val twoColumns = layout.widthDp >= 720
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .tabContentPadding()
            .verticalScroll(rememberScrollState())
            .padding(
                start = 16.dp,
                top = 8.dp,
                end = 16.dp,
                bottom = com.github.tvbox.osc.mobile.ui.adaptive.bottomNavClearance(
                    132.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                ),
            )
            .then(if (twoColumns) Modifier else Modifier.readableWidth()),
    ) {
        Text(
            "设置",
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            color = scheme.onSurface,
            modifier = Modifier.padding(start = 4.dp, top = 12.dp),
        )

        val contentGroups: @Composable () -> Unit = {
            SettingsGroup("内容源") {
                SettingsRow(icon = Icons.Rounded.Link, iconColor = SettingsTint.Blue, title = "接口配置", onClick = onEditApi)
                SettingsRow(icon = Icons.Rounded.LiveTv, iconColor = SettingsTint.Red, title = "直播配置", onClick = onLiveConfig)
                SettingsRow(icon = Icons.Rounded.VideoLibrary, iconColor = SettingsTint.Orange, title = "短剧源归类", onClick = onShortDramaSources)
                SettingsRow(icon = Icons.Rounded.Movie, iconColor = SettingsTint.Teal, title = "TMDB 配置",
                    value = if (tmdbConfigured) "已配置" else "未配置",
                    onClick = onTmdbConfig,
                    divider = false,
                )
            }

            SettingsGroup("播放") {
                SettingsRow(icon = Icons.Rounded.SmartDisplay, iconColor = SettingsTint.Green, title = "播放设置", value = playbackSubtitle(), onClick = onPlaybackSetting)
                SettingsRow(icon = Icons.Rounded.Subtitles, iconColor = SettingsTint.Pink, title = "弹幕外观",
                    value = remember(danmakuStyleVersion) { com.github.tvbox.osc.mobile.ui.danmaku.danmakuStyleSubtitle() },
                    onClick = onDanmakuStyleSetting,
                    divider = false,
                )
            }
        }
        val otherGroups: @Composable () -> Unit = {
            SettingsGroup("个性化") {
                SettingsRow(icon = Icons.Rounded.Palette, iconColor = SettingsTint.Purple, title = "主题与外观", value = themeSubtitle(themeConfig), onClick = onThemeSetting)
                SettingsRow(icon = Icons.Rounded.Wallpaper, iconColor = SettingsTint.Indigo, title = "壁纸背景", value = wallpaperSubtitle(wallpaperState), onClick = onWallpaperSetting)
                SettingsRow(icon = Icons.Rounded.Recommend, iconColor = SettingsTint.Amber, title = "追剧推荐",
                    value = if (RecommendStore.enabled) "已启用" else "未启用",
                    onClick = onRecommendSetting,
                    divider = false,
                )
            }

            SettingsGroup("服务与存储") {
                SettingsRow(icon = Icons.Rounded.Tune, iconColor = SettingsTint.Slate, title = "高级配置",
                    value = if (advancedCount == 0) "未配置" else "已配置 $advancedCount 项",
                    onClick = onAdvancedConfig,
                )
                SettingsRow(icon = Icons.Rounded.CleaningServices, iconColor = SettingsTint.Gray, title = "清除缓存",
                    value = cacheSize ?: "计算中…",
                    onClick = {
                        val size = cacheSize
                        if (size == null || size == "0B") {
                            Toast.makeText(context, "缓存已清空", Toast.LENGTH_SHORT).show()
                        } else {
                            showClearCache = true
                        }
                    },
                    divider = false,
                )
            }

            SettingsGroup("其他") {
                SettingsRow(icon = Icons.Rounded.Tune, iconColor = SettingsTint.Green, title = "插件管理",
                    value = installedPluginCount?.let { "$it 个已安装 · 独立更新" } ?: "读取中…",
                    onClick = onPluginManager,
                )
                SettingsRow(icon = Icons.Rounded.History, iconColor = SettingsTint.Cyan, title = "更新日志",
                    value = "v${versionName(context)}",
                    onClick = onChangelog,
                )
                SettingsRow(icon = Icons.Rounded.Gavel, iconColor = SettingsTint.Brown, title = "免责声明", onClick = { showDisclaimer = true })
                SettingsRow(icon = Icons.Rounded.Info, iconColor = SettingsTint.Blue, title = "关于 Koreplay",
                    value = "v${versionName(context)}",
                    onClick = onAbout,
                    divider = false,
                )
            }
        }

        if (twoColumns) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(1f)) { contentGroups() }
                Column(Modifier.weight(1f)) { otherGroups() }
            }
        } else {
            contentGroups()
            otherGroups()
        }
    }

    if (showClearCache) {
        BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { showClearCache = false },
            containerColor = scheme.surface,
            title = { Text("清除缓存", color = scheme.onSurface) },
            text = {
                Text(
                    "将清除图片、网络请求缓存，以及已下载的爬虫包（jar / py / js）；清完重新拉一遍接口和首页。",
                    color = scheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearCache = false
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                context.cacheDir.listFiles().orEmpty().forEach { it.deleteRecursively() }
                                context.externalCacheDir?.listFiles()?.forEach { it.deleteRecursively() }
                                com.github.tvbox.osc.util.FileUtils.clearSpiderCacheFiles()
                            }
                            // 光删文件不够：内存里的 spider 和已编译的包还活着
                            com.github.tvbox.osc.api.ApiConfig.get().clearSpiderCache()
                            com.github.tvbox.osc.viewmodel.SourceViewModel.clearRuntimeCache()
                            cacheSize = "0B"
                            Toast.makeText(context, "已清除缓存，正在重新加载接口", Toast.LENGTH_SHORT).show()
                            onCacheCleared()
                        }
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
                        .heightIn(max = minOf(420.dp, com.github.tvbox.osc.mobile.ui.adaptive.adaptiveSheetHeight(0.6f, 0.55f)))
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

/** 壁纸入口副标题（PeekPro _buildWallpaperSubtitle）：已启用 · 类型 / 未启用 */
private fun wallpaperSubtitle(
    state: com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperState,
): String =
    if (state.enabled && state.hasValidWallpaper) "已启用 · ${state.type.label}" else "未启用"

private fun versionName(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
}.getOrDefault("")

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
