package com.github.tvbox.osc.mobile.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.tvbox.osc.mobile.MainActivity
import com.github.tvbox.osc.mobile.data.ApiConfigViewModel
import com.github.tvbox.osc.mobile.data.DetailViewModel
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.data.HomeViewModel
import com.github.tvbox.osc.mobile.ui.detail.DetailScreen
import com.github.tvbox.osc.mobile.ui.glass.GlassSurface
import com.github.tvbox.osc.mobile.ui.home.HomeScreen
import com.github.tvbox.osc.mobile.ui.settings.ApiConfigScreen
import com.github.tvbox.osc.mobile.ui.settings.ApiPickerDialog
import com.github.tvbox.osc.mobile.ui.settings.SettingsScreen
import com.github.tvbox.osc.mobile.ui.theme.GlassBase
import com.github.tvbox.osc.mobile.ui.theme.NavInactive
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

private enum class Tab(
    val label: String,
    val icon: ImageVector,
    val activeIcon: ImageVector,
) {
    Home("首页", Icons.Outlined.Home, Icons.Rounded.Home),
    Channel("频道", Icons.Outlined.LiveTv, Icons.Rounded.LiveTv),
    Settings("设置", Icons.Outlined.Settings, Icons.Rounded.Settings),
}

private enum class Page { Tabs, Detail, ApiList }

@Composable
fun MobileRoot() {
    val hazeState = rememberHazeState()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    var page by remember { mutableStateOf(Page.Tabs) }
    var tab by remember { mutableStateOf(Tab.Home) }
    var showAbout by remember { mutableStateOf(false) }
    var showApiPicker by remember { mutableStateOf(false) }
    var detailItem by remember { mutableStateOf<VodItem?>(null) }

    val homeVm: HomeViewModel = viewModel()
    val homeState by homeVm.state.collectAsStateWithLifecycle()
    val detailVm: DetailViewModel = viewModel()
    val detailState by detailVm.state.collectAsStateWithLifecycle()
    val openingItem by detailVm.openingItem.collectAsStateWithLifecycle()
    val apiVm: ApiConfigViewModel = viewModel()
    val apiLines by apiVm.lines.collectAsStateWithLifecycle()
    val activeApiUrl by apiVm.activeUrl.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        if (activity != null) homeVm.load(activity)
    }

    DisposableEffect(activity, detailVm) {
        val host = activity as? MainActivity
        val handler: () -> Boolean = {
            when {
                detailVm.cancelOpening() -> true
                page == Page.Detail -> {
                    detailVm.close()
                    page = Page.Tabs
                    true
                }
                else -> false
            }
        }
        host?.onSpiderFinish = handler
        onDispose {
            host?.let { if (it.onSpiderFinish === handler) it.onSpiderFinish = null }
            detailVm.cancelOpening()
        }
    }

    // 用户换页/换源时，迟到的详情响应不能再把界面拉回详情。
    LaunchedEffect(page, tab, homeState.sourceKey, homeState.selectedTypeId) {
        detailVm.cancelOpening()
    }

    val openItem: (VodItem) -> Unit = { item ->
        android.util.Log.i(
            "MobileVodClick",
            "tap source=${item.sourceKey} id=${item.id} name=${item.name} tag=${item.tag} action=${item.action}",
        )
        // TV GridFragment 的 action/folder/cover 优先级不变；普通项先请求详情。
        when {
            item.action != null -> {
                detailVm.cancelOpening()
                homeVm.performAction(item)
            }
            item.isCategoryEntry -> {
                detailVm.cancelOpening()
                homeVm.openFolder(item.id)
                page = Page.Tabs
            }
            else -> {
                android.util.Log.i("MobileVodClick", "dispatch=detail-request id=${item.id} name=${item.name}")
                detailVm.open(
                    item,
                    detailVm.sourceNameOf(item.sourceKey),
                    onReady = {
                        android.util.Log.i("MobileVodClick", "navigate=detail id=${item.id}")
                        detailItem = item
                        page = Page.Detail
                    },
                    onError = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
                )
            }
        }
    }

    // spider 扩展动作的提示（对应 TV 端 actionResult 的 msg Toast）
    val actionMessage by homeVm.actionMessage.collectAsStateWithLifecycle()
    LaunchedEffect(actionMessage) {
        actionMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            homeVm.clearActionMessage()
        }
    }

    // 系统返回：先退二级页，再退文件夹，再退到首页 tab，最后才交回系统退出
    BackHandler(enabled = openingItem != null || page != Page.Tabs || homeState.canGoBack || tab != Tab.Home) {
        when {
            detailVm.cancelOpening() -> Unit
            page != Page.Tabs -> {
                detailVm.close()
                page = Page.Tabs
            }
            homeState.canGoBack -> homeVm.closeFolder()
            else -> tab = Tab.Home
        }
    }

    AnimatedContent(
        targetState = page,
        transitionSpec = {
            // 层级越深越靠右，返回时反向滑出
            if (targetState.ordinal > initialState.ordinal) {
                slideInHorizontally { it } togetherWith slideOutHorizontally { -it / 4 }
            } else {
                slideInHorizontally { -it / 4 } togetherWith slideOutHorizontally { it }
            }
        },
        label = "page",
    ) { current ->
        when (current) {
            Page.Tabs -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .hazeSource(hazeState)
                ) {
                    Box(Modifier.weight(1f)) {
                        when (tab) {
                            Tab.Home -> HomeScreen(
                                state = homeState,
                                onRetry = { activity?.let { homeVm.load(it, force = true) } },
                                onGoSettings = { tab = Tab.Settings },
                                onOpenApi = { showApiPicker = true },
                                onRefreshApi = {
                                    Toast.makeText(context, "正在刷新接口...", Toast.LENGTH_SHORT).show()
                                    activity?.let { homeVm.load(it, force = true) }
                                },
                                onOpenFolder = { homeVm.openFolder(it.id) },
                                onOpenDetail = openItem,
                                onFolderBack = homeVm::closeFolder,
                                onSelectCategory = homeVm::selectCategory,
                                onSelectFilter = homeVm::selectFilter,
                                onToggleFilters = homeVm::toggleFilters,
                                onCycleStyle = {
                                    homeVm.cycleDisplayStyle()
                                    Toast.makeText(
                                        context,
                                        "切换显示样式: ${homeVm.state.value.displayStyle.toastLabel}",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                                onLoadMore = homeVm::loadMore,
                                onRefresh = homeVm::refresh,
                                onSwitchSite = homeVm::switchSiteByKey,
                            )

                            Tab.Channel -> Placeholder("频道页待实现")

                            Tab.Settings -> SettingsScreen(
                                onEditApi = {
                                    apiVm.refresh()
                                    page = Page.ApiList
                                },
                                onAbout = { showAbout = true },
                            )
                        }
                    }
                    // 首页列表自带底部留白，其余页用占位避开导航栏
                    if (tab != Tab.Home) Spacer(Modifier.height(96.dp))
                }

                BottomNavBar(
                    hazeState = hazeState,
                    current = tab,
                    onSelect = { tab = it },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
                if (openingItem != null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().statusBarsPadding().align(Alignment.TopCenter))
                }
            }

            Page.Detail -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                DetailScreen(
                    state = detailState,
                    showKey = detailItem?.let { "${it.sourceKey}#${it.id}" }.orEmpty(),
                    onBack = {
                        detailVm.close()
                        page = Page.Tabs
                    },
                    onRetry = detailVm::retry,
                    onSelectSource = detailVm::selectSource,
                    onSelectEpisode = detailVm::selectEpisode,
                    onPlay = detailVm::play,
                    onToggleReversed = detailVm::toggleReversed,
                    onToggleEpisodeLayout = detailVm::toggleEpisodeLayout,
                    onToggleSummary = detailVm::toggleSummary,
                    onLoadRecommend = detailVm::loadRecommend,
                    onQuickSearch = detailVm::quickSearch,
                    onOpenItem = openItem,
                )
                if (openingItem != null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().statusBarsPadding().align(Alignment.TopCenter))
                }
            }

            Page.ApiList -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                ApiConfigScreen(
                    onBack = { page = Page.Tabs },
                    onApplied = {
                        activity?.let { homeVm.load(it, force = true) }
                    },
                )
            }
        }
    }

    if (showApiPicker) {
        ApiPickerDialog(
            lines = apiLines,
            activeUrl = activeApiUrl,
            onDismiss = { showApiPicker = false },
            onManage = {
                showApiPicker = false
                apiVm.refresh()
                page = Page.ApiList
            },
            onSwitch = { line ->
                showApiPicker = false
                activity?.let { act ->
                    apiVm.apply(line, act) {
                        homeVm.load(act, force = true)
                        Toast.makeText(context, "已切换到\"${line.name}\"", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    if (showAbout) {
        AboutDialog(versionName(context)) { showAbout = false }
    }
}

@Composable
private fun Placeholder(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AboutDialog(version: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Koreplay", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface) },
        text = {
            Text(
                text = "版本 $version\n影视聚合播放器",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("好", color = MaterialTheme.colorScheme.primary)
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
    )
}

/** 底部导航：悬浮胶囊，图标 + 文字，选中主色 */
@Composable
private fun BottomNavBar(
    hazeState: HazeState,
    current: Tab,
    onSelect: (Tab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(30.dp)

    GlassSurface(
        hazeState = hazeState,
        shape = shape,
        radius = 25.dp,
        tint = scheme.surface.copy(alpha = 0.70f),
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 32.dp, end = 32.dp, bottom = 10.dp)
            .height(52.dp)
            .shadow(
                elevation = 16.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.12f),
                spotColor = Color.Black.copy(alpha = 0.2f),
            ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .border(1.dp, scheme.outlineVariant, shape),
        ) {
            Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Tab.entries.forEach { entry ->
                    val selected = entry == current
                    val tint = if (selected) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.6f)
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(
                                interactionSource = interaction,
                                indication = null,
                            ) { onSelect(entry) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = if (selected) entry.activeIcon else entry.icon,
                            contentDescription = entry.label,
                            tint = tint,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = entry.label,
                            fontSize = 10.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = tint,
                        )
                    }
                }
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

private fun versionName(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
}.getOrDefault("")
