package com.github.tvbox.osc.mobile.ui.settings

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.cache.CacheCenter
import com.github.tvbox.osc.mobile.extension.MobileExtensions
import com.github.tvbox.osc.mobile.extension.SettingsEntry
import com.github.tvbox.osc.mobile.plugins.PluginPackageInstaller
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.ui.Page
import com.github.tvbox.osc.mobile.ui.adaptive.NavigationScrollToTop
import com.github.tvbox.osc.mobile.ui.adaptive.bottomNavClearance
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import com.github.tvbox.osc.mobile.ui.adaptive.tabContentPadding
import com.github.tvbox.osc.mobile.ui.adaptive.windowLayout
import com.github.tvbox.osc.mobile.ui.danmaku.danmakuStyleSubtitle
import com.github.tvbox.osc.mobile.ui.home.rfw.RfwThemeStore
import com.github.tvbox.osc.mobile.ui.player.aiSubtitleSummary
import com.github.tvbox.osc.mobile.ui.theme.ThemeState
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperState
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore
import com.github.tvbox.osc.mobile.ui.wallpaper.hasValidWallpaper
import com.github.tvbox.osc.player.danmu.DanmuStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private data class SettingsMenuItem(
    val title: String,
    val icon: ImageVector,
    val tint: Color,
    val value: String? = null,
    val subtitle: String? = null,
    val keywords: String = "",
    val links: List<SettingsSearchLink> = emptyList(),
    val open: (SettingsSearchLink?) -> Unit,
)

/** 设置首页的分组和搜索入口共用同一份菜单。 */
@Composable
internal fun SettingsScreen(
    onOpenPage: (Page, SettingsSearchLocation?) -> Unit,
    onExtensionEntry: (SettingsEntry, SettingsSearchLocation?) -> Unit,
    onAbout: () -> Unit,
    onPluginManager: () -> Unit,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val themeConfig by ThemeState.config.collectAsStateWithLifecycle()
    val wallpaperState by WallpaperStore.state.collectAsStateWithLifecycle()
    // null 只显示搜索图标，空字符串表示已展开、等待输入。
    var searchQuery by rememberSaveable { mutableStateOf<String?>(null) }
    var cacheSize by remember { mutableStateOf<String?>(null) }
    var installedPluginCount by remember { mutableStateOf<Int?>(null) }
    var showDisclaimer by remember { mutableStateOf(false) }
    val tmdbConfigured = remember { TmdbApi.isConfigured }
    val danmakuStyleVersion = DanmuStyle.current().version
    val version = remember(context) { "v${versionName(context)}" }

    LaunchedEffect(Unit) {
        delay(600)
        RfwThemeStore.prewarm(context)
    }
    LaunchedEffect(Unit) {
        cacheSize = runCatching { formatBytes(CacheCenter.scan(context).total) }.getOrNull()
        installedPluginCount = withContext(Dispatchers.IO) {
            PluginPackageInstaller.installedPlugins(context).size
        }
    }

    fun page(
        title: String,
        icon: ImageVector,
        tint: Color,
        destination: Page,
        value: String? = null,
        subtitle: String? = null,
        keywords: String = "",
    ) = SettingsMenuItem(title, icon, tint, value, subtitle, keywords, settingsSearchLinks[destination].orEmpty()) { link ->
        onOpenPage(link?.page ?: destination, link?.location)
    }

    val groups = linkedMapOf(
        "内容源" to listOf(
            page("接口配置", Icons.Rounded.Link, SettingsTint.Blue, Page.ApiList, keywords = "接口 站源 API 订阅"),
            page("直播配置", Icons.Rounded.LiveTv, SettingsTint.Red, Page.LiveConfig, keywords = "直播源 IPTV m3u"),
            page("特殊源归类", Icons.Rounded.VideoLibrary, SettingsTint.Orange, Page.SpecialSources,
                subtitle = "短剧、小说、漫画、听书"),
            page("TMDB 配置", Icons.Rounded.Movie, SettingsTint.Teal, Page.TmdbConfig,
                value = if (tmdbConfigured) "已配置" else "未配置"),
        ),
        "播放" to listOf(
            page("播放设置", Icons.Rounded.SmartDisplay, SettingsTint.Green, Page.PlaybackSetting, value = playbackSubtitle()),
            page("AI 字幕", Icons.Rounded.Translate, SettingsTint.Teal, Page.AiSubtitle, value = aiSubtitleSummary(), keywords = "字幕翻译"),
            page("弹幕外观", Icons.Rounded.Subtitles, SettingsTint.Pink, Page.DanmakuStyleSetting,
                value = remember(danmakuStyleVersion) { danmakuStyleSubtitle() }),
        ),
        "个性化" to listOf(
            page("主题与外观", Icons.Rounded.Palette, SettingsTint.Purple, Page.ThemeSetting, value = themeSubtitle(themeConfig),
                keywords = "界面 皮肤"),
            page("首页DIY", Icons.Rounded.DashboardCustomize, SettingsTint.Pink, Page.RfwTheme, keywords = "首页布局 首页主题"),
            page("底部导航栏", Icons.Rounded.ViewWeek, SettingsTint.Teal, Page.NavigationSetting,
                value = if (themeConfig.navigation.enabled) {
                    "${themeConfig.navigation.layout.label} · ${themeConfig.navigation.material.label}"
                } else {
                    "跟随主题"
                },
                keywords = "底栏 侧栏 标签栏 tab",
            ),
            page("壁纸背景", Icons.Rounded.Wallpaper, SettingsTint.Indigo, Page.WallpaperSetting, value = wallpaperSubtitle(wallpaperState)),
        ),
        "服务与存储" to listOf(
            page("备份与同步", Icons.Rounded.Backup, SettingsTint.Blue, Page.BackupSync, value = "本地备份 · WebDAV"),
            page("存储与缓存", Icons.Rounded.CleaningServices, SettingsTint.Teal, Page.CacheManage, value = cacheSize ?: "计算中…"),
            page("局域网遥控", Icons.Rounded.Wifi, SettingsTint.Green, Page.LanRemote,
                value = if (com.orhanobut.hawk.Hawk.get(com.github.tvbox.osc.util.HawkConfig.LAN_REMOTE_ENABLED, false) == true) {
                    "已开启 · 需配对码"
                } else {
                    "仅本机"
                },
                keywords = "手机遥控 配对码 遥控器 局域网",
            ),
            page("日志与诊断", Icons.Rounded.BugReport, SettingsTint.Red, Page.LogSettings, value = "崩溃日志 · 问题排查"),
        ),
        "其他" to listOf(
            SettingsMenuItem(
                "插件管理", Icons.Rounded.Tune, SettingsTint.Green,
                value = installedPluginCount?.let { "$it 个已安装 · 独立更新" } ?: "读取中…",
                keywords = "安装插件 更新插件 卸载插件 插件市场",
            ) { onPluginManager() },
            page("更新日志", Icons.Rounded.History, SettingsTint.Cyan, Page.Changelog, value = version, keywords = "版本记录 版本历史"),
            SettingsMenuItem("免责声明", Icons.Rounded.Gavel, SettingsTint.Brown) { showDisclaimer = true },
            SettingsMenuItem("关于 视界", Icons.Rounded.Info, SettingsTint.Blue, value = version,
                keywords = "版本号 官网 反馈 许可 开源协议") { onAbout() },
        ),
    )
    val extensionEntries = MobileExtensions.registry.settingsEntries
    val extensions = remember(extensionEntries) { extensionEntries.groupBy { it.group } }
    val groupOrder = remember(extensions) {
        groups.keys.toList().dropLast(1) + (extensions.keys - groups.keys) + groups.keys.last()
    }
    val menu = groupOrder.associateWith { group ->
        val (leading, trailing) = extensions[group].orEmpty().partition { it.order < 0 }
        fun extensionItem(entry: SettingsEntry) = SettingsMenuItem(
            entry.title, entry.icon, entry.iconColor, value = entry.value(),
            links = entry.searchLinks.map {
                SettingsSearchLink(it.title, it.keywords, SettingsSearchLocation(it.anchor, it.section), path = it.section)
            },
        ) { link -> onExtensionEntry(entry, link?.location) }
        leading.map(::extensionItem) + groups[group].orEmpty() + trailing.map(::extensionItem)
    }
    val searchEntries = remember(extensionEntries, onOpenPage, onExtensionEntry, onAbout, onPluginManager) {
        menu.flatMap { (group, items) ->
            items.flatMap { item ->
                val path = "$group › ${item.title}"
                listOf(
                    SettingsSearchResult(
                        title = item.title,
                        path = group,
                        keywords = "${item.keywords} ${item.subtitle.orEmpty()}",
                        icon = item.icon,
                        iconColor = item.tint,
                    ) { item.open(null) },
                ) + item.links.map { link ->
                    val linkPath = link.path?.takeUnless { it == link.title }?.let { "$path › $it" } ?: path
                    SettingsSearchResult(
                        title = link.title,
                        path = linkPath,
                        keywords = link.keywords,
                        icon = item.icon,
                        iconColor = item.tint,
                    ) { item.open(link) }
                }
            }
        }
    }

    val twoColumns = windowLayout().widthDp >= 720
    val settingsScroll = rememberScrollState()
    var resultsScrolled by remember { mutableStateOf(false) }
    NavigationScrollToTop(settingsScroll)
    val closeSearch: () -> Unit = {
        focusManager.clearFocus()
        keyboard?.hide()
        searchQuery = null
    }
    BackHandler(enabled = searchQuery != null && !showDisclaimer, onBack = closeSearch)

    val bottomPadding = bottomNavClearance(
        132.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
    )
    val query = searchQuery.orEmpty()
    val headerElevated = if (query.isNotBlank()) resultsScrolled else settingsScroll.value > 0
    val headerDividerAlpha by animateFloatAsState(if (headerElevated) 1f else 0f, tween(180), label = "settingsHeaderDivider")
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .tabContentPadding()
            .imePadding()
            .then(if (twoColumns) Modifier else Modifier.readableWidth()),
    ) {
        SettingsSearchHeader(searchQuery, onQueryChange = { searchQuery = it }, onClose = closeSearch)
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f * headerDividerAlpha),
        )

        if (query.isNotBlank()) {
            SettingsSearchResults(
                query, searchEntries,
                Modifier.weight(1f).readableWidth().padding(horizontal = 16.dp),
                bottomPadding = bottomPadding,
                onScrolledChange = { resultsScrolled = it },
            )
        } else {
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(settingsScroll)
                    .padding(start = 16.dp, end = 16.dp, bottom = bottomPadding),
            ) {
                if (twoColumns) {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        Column(Modifier.weight(1f)) {
                            groupOrder.filter { it == "内容源" || it == "播放" || it == "其他" }
                                .forEach { SettingsMenuGroup(it, menu.getValue(it)) }
                        }
                        Column(Modifier.weight(1f)) {
                            groupOrder.filterNot { it == "内容源" || it == "播放" || it == "其他" }
                                .forEach { SettingsMenuGroup(it, menu.getValue(it)) }
                        }
                    }
                } else {
                    menu.forEach { (group, items) -> SettingsMenuGroup(group, items) }
                }
            }
        }
    }

    if (showDisclaimer) {
        DisclaimerDialog(onDismiss = { showDisclaimer = false })
    }
}

@Composable
private fun SettingsMenuGroup(title: String, items: List<SettingsMenuItem>) {
    SettingsGroup(title) {
        items.forEachIndexed { index, item ->
            SettingsRow(
                title = item.title,
                icon = item.icon,
                iconColor = item.tint,
                value = item.value,
                subtitle = item.subtitle,
                divider = index < items.lastIndex,
                onClick = { item.open(null) },
            )
        }
    }
}

private fun wallpaperSubtitle(state: WallpaperState): String =
    if (state.enabled && state.hasValidWallpaper) "已启用 · ${state.type.label}" else "未启用"

private fun versionName(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
}.getOrDefault("")
