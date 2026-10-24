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
import androidx.compose.runtime.rememberCoroutineScope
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
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbAutoScraper
import com.github.tvbox.osc.mobile.tmdb.TmdbNavAction
import com.github.tvbox.osc.mobile.tmdb.TmdbNavigator
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbConfigScreen
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbDetailScreen
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbDetailViewModel
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbEditMatchSheet
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbMatchFailedSheet
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbPersonScreen
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbPersonSheet
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbSeasonScreen
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbSourceMatchScreen
import com.github.tvbox.osc.mobile.ui.tmdb.TmdbVodRef
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.launch

private enum class Tab(
    val label: String,
    val icon: ImageVector,
    val activeIcon: ImageVector,
) {
    Home("首页", Icons.Outlined.Home, Icons.Rounded.Home),
    Channel("频道", Icons.Outlined.LiveTv, Icons.Rounded.LiveTv),
    Settings("设置", Icons.Outlined.Settings, Icons.Rounded.Settings),
}

private enum class Page { Tabs, Detail, ApiList, TmdbConfig, TmdbSourceMatch, Search, Favorite, History }

/** TMDB 页面栈：Detail 可叠加 Person/Season/新 Detail */
private sealed interface TmdbRoute {
    data class Detail(
        val tmdbId: Int,
        val isMovie: Boolean,
        val vodRef: TmdbVodRef?,
    ) : TmdbRoute

    data class Person(val personId: Int) : TmdbRoute
    data class Season(val tvId: Int, val seasonNumber: Int, val tvName: String?) : TmdbRoute
}

@Composable
fun MobileRoot() {
    val hazeState = rememberHazeState()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()

    var page by remember { mutableStateOf(Page.Tabs) }
    var tab by remember { mutableStateOf(Tab.Home) }
    var showAbout by remember { mutableStateOf(false) }
    var showApiPicker by remember { mutableStateOf(false) }
    var detailItem by remember { mutableStateOf<VodItem?>(null) }
    // 页面切换方向：TMDB↔详情等跳转的进/退场与 Page 序号无关，显式记录
    var navForward by remember { mutableStateOf(true) }

    // TMDB 导航栈与弹窗：栈非空时作为全屏覆盖层盖在当前页上面，
    // 不切换 page —— 播放详情页的 PlayerSession 不会被销毁，返回继续播
    var tmdbStack by remember { mutableStateOf<List<TmdbRoute>>(emptyList()) }
    // 播放器「剧情」侧边面板（tmdbId, isMovie, title）+ 两段式关闭动画
    var tmdbPlotPanel by remember { mutableStateOf<Triple<Int, Boolean, String>?>(null) }
    var tmdbPlotVisible by remember { mutableStateOf(false) }
    var tmdbMatchLoading by remember { mutableStateOf<String?>(null) }
    var tmdbMatchFailed by remember { mutableStateOf<TmdbNavAction.MatchFailed?>(null) }
    var tmdbPendingItem by remember { mutableStateOf<VodItem?>(null) }
    var tmdbNetworkError by remember { mutableStateOf<TmdbNavAction.NetworkError?>(null) }
    var tmdbEditMatchFor by remember { mutableStateOf<TmdbRoute.Detail?>(null) }
    var personSheet by remember { mutableStateOf<Pair<Int, String?>?>(null) }

    val homeVm: HomeViewModel = viewModel()
    val homeState by homeVm.state.collectAsStateWithLifecycle()
    val detailVm: DetailViewModel = viewModel()
    val detailState by detailVm.state.collectAsStateWithLifecycle()
    val openingItem by detailVm.openingItem.collectAsStateWithLifecycle()
    val apiVm: ApiConfigViewModel = viewModel()
    val apiLines by apiVm.lines.collectAsStateWithLifecycle()
    val activeApiUrl by apiVm.activeUrl.collectAsStateWithLifecycle()
    val searchVm: com.github.tvbox.osc.mobile.data.SearchViewModel = viewModel()
    val libraryVm: com.github.tvbox.osc.mobile.data.LibraryViewModel = viewModel()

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

    // 自动刮削：列表数据到齐后后台匹配（并发 2、间隔 300ms，见 TmdbAutoScraper）
    LaunchedEffect(
        homeState.sourceKey, homeState.selectedTypeId, homeState.selectedFilters,
        homeState.page, homeState.items,
    ) {
        if (homeState.items.isEmpty()) return@LaunchedEffect
        TmdbAutoScraper.scrapeList(
            sourceKey = homeState.sourceKey.ifEmpty { null },
            sessionKey = "${homeState.sourceKey}|${homeState.selectedTypeId}|${homeState.selectedFilters}|${homeState.page}",
            items = homeState.items.map { Triple(it.id, it.name, it.action == null && !it.isFolder && !it.id.contains("msearch:")) },
        )
    }

    val openVodDetail: (VodItem) -> Unit = { item ->
        detailVm.open(
            item,
            detailVm.sourceNameOf(item.sourceKey),
            onReady = {
                detailItem = item
                navForward = true
                page = Page.Detail
            },
            onError = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
        )
    }

    /** 收藏/历史点开：站源还在就走详情（TV CollectActivity 逻辑），源没了退回搜索 */
    val openLibraryItem: (VodItem, String?, Int) -> Unit = { item, resumeFlag, resumeIndex ->
        val sourceMissing = item.sourceKey.isNotEmpty() &&
            com.github.tvbox.osc.api.ApiConfig.get().getSource(item.sourceKey) == null
        if (sourceMissing) {
            navForward = true
            searchVm.onInput(item.name)
            searchVm.search(item.name)
            page = Page.Search
        } else {
            detailVm.open(
                item,
                detailVm.sourceNameOf(item.sourceKey),
                onReady = {
                    detailItem = item
                    navForward = true
                    page = Page.Detail
                },
                onError = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
                resumeFlag = resumeFlag,
                resumeIndex = resumeIndex,
            )
        }
    }

    val openTmdbDetail: (Int, Boolean, TmdbVodRef?) -> Unit = { tmdbId, isMovie, vodRef ->
        navForward = true
        tmdbStack = tmdbStack + TmdbRoute.Detail(tmdbId, isMovie, vodRef)
    }

    /** 退一级 TMDB 栈；栈退空后覆盖层整体滑出，露出原页面（播放状态保持） */
    val popTmdb: () -> Unit = {
        navForward = false
        tmdbStack = tmdbStack.dropLast(1)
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
                // TMDB 匹配链（PeekPro TmdbNavigator）：未配置/关闭时直接 VOD 详情
                val tmdbActive = TmdbApi.isConfigured &&
                    TmdbStore.integrationEnabled &&
                    TmdbStore.isSourceMatchEnabled(item.sourceKey) &&
                    !item.id.contains("msearch:")
                if (!tmdbActive) {
                    openVodDetail(item)
                } else {
                    tmdbPendingItem = item
                    scope.launch {
                        tmdbMatchLoading = item.name
                        val vodRef = TmdbVodRef(item.sourceKey, item.id, item.name, item.pic)
                        when (val action = TmdbNavigator.resolve(item.name, item.sourceKey, item.id)) {
                            is TmdbNavAction.OpenVod -> openVodDetail(item)
                            is TmdbNavAction.OpenTmdb -> {
                                TmdbStore.saveMatch(
                                    item.sourceKey, item.id,
                                    TmdbStore.SavedMatch(action.tmdbId, action.isMovie, item.name, null, null),
                                )
                                openTmdbDetail(action.tmdbId, action.isMovie, vodRef)
                            }
                            is TmdbNavAction.MatchFailed -> tmdbMatchFailed = action
                            is TmdbNavAction.NetworkError -> tmdbNetworkError = action
                        }
                        tmdbMatchLoading = null
                    }
                }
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

    // 系统返回：先关剧情面板 → 退 TMDB 栈 → 取消加载 → 退详情页、文件夹，最后回首页 tab
    BackHandler(
        enabled = tmdbPlotPanel != null || tmdbStack.isNotEmpty() || openingItem != null || page != Page.Tabs || homeState.canGoBack || tab != Tab.Home,
    ) {
        when {
            tmdbPlotVisible -> tmdbPlotVisible = false
            tmdbStack.isNotEmpty() -> popTmdb()
            detailVm.cancelOpening() -> Unit
            page == Page.TmdbConfig || page == Page.TmdbSourceMatch || page == Page.ApiList ||
                page == Page.Search || page == Page.Favorite || page == Page.History -> {
                navForward = false
                page = Page.Tabs
            }
            page == Page.Detail -> {
                navForward = false
                detailVm.close()
                page = Page.Tabs
            }
            homeState.canGoBack -> homeVm.closeFolder()
            else -> tab = Tab.Home
        }
    }

    Box(Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                // 显式方向：前进整页滑入，返回反向滑出（TMDB→详情是前进，序号反而变小）
                if (navForward) {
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
                    .background(MaterialTheme.colorScheme.background),
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .hazeSource(hazeState),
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
                                onSearch = {
                                    // PeekPro 每次进搜索页都是新实例：清掉上一次的关键词，回到热搜视图
                                    searchVm.clearInput()
                                    navForward = true
                                    page = Page.Search
                                },
                                onHistory = {
                                    navForward = true
                                    page = Page.History
                                },
                                onFavorite = {
                                    navForward = true
                                    page = Page.Favorite
                                },
                            )

                            Tab.Channel -> Placeholder("频道页待实现")

                            Tab.Settings -> SettingsScreen(
                                onEditApi = {
                                    apiVm.refresh()
                                    navForward = true
                                    page = Page.ApiList
                                },
                                onAbout = { showAbout = true },
                                onTmdbConfig = {
                                    navForward = true
                                    page = Page.TmdbConfig
                                },
                            )
                        }
                    }
                    // 频道占位页避开导航栏；设置页与首页一致：内容延伸到屏底，
                    // 靠列表自身底部留白让出导航栏，玻璃胶囊后面才不会出现硬切线
                    if (tab == Tab.Channel) Spacer(Modifier.height(96.dp))
                }

                BottomNavBar(
                    hazeState = hazeState,
                    current = tab,
                    onSelect = { tab = it },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
                if (openingItem != null || tmdbMatchLoading != null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().statusBarsPadding().align(Alignment.TopCenter))
                }
                tmdbMatchLoading?.let { name ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "正在匹配影视信息…\n$name",
                            color = Color.White,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.Black.copy(alpha = 0.7f))
                                .padding(horizontal = 22.dp, vertical = 16.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            fontSize = 14.sp,
                        )
                    }
                }
            }

            Page.Detail -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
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
                    onQuickSearch = detailVm::quickSearchMulti,
                    onQuickSelectSource = detailVm::selectQuickSource,
                    onOpenItem = openItem,
                    onOpenTmdbDetail = openTmdbDetail,
                    onOpenPersonSheet = { personId, name -> personSheet = personId to name },
                    onOpenTmdbPlot = { tmdbId, isMovie, title ->
                        tmdbPlotPanel = Triple(tmdbId, isMovie, title)
                        tmdbPlotVisible = true
                    },
                    isFavorite = detailState.isFavorite,
                    onToggleFavorite = detailVm::toggleFavorite,
                    onHistoryProgress = detailVm::updateHistoryProgress,
                )
                if (openingItem != null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().statusBarsPadding().align(Alignment.TopCenter))
                }
            }

            Page.ApiList -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                ApiConfigScreen(
                    onBack = { page = Page.Tabs },
                    onApplied = {
                        activity?.let { homeVm.load(it, force = true) }
                    },
                )
            }

            Page.TmdbConfig -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                TmdbConfigScreen(
                    onBack = { page = Page.Tabs },
                    onOpenSourceMatch = { page = Page.TmdbSourceMatch },
                )
            }

            Page.TmdbSourceMatch -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                TmdbSourceMatchScreen(onBack = { page = Page.TmdbConfig })
            }

            Page.Search -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                com.github.tvbox.osc.mobile.ui.search.SearchScreen(
                    vm = searchVm,
                    onBack = {
                        navForward = false
                        page = Page.Tabs
                    },
                    onOpenItem = openItem,
                )
            }

            Page.Favorite -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                com.github.tvbox.osc.mobile.ui.library.FavoriteScreen(
                    vm = libraryVm,
                    onBack = {
                        navForward = false
                        page = Page.Tabs
                    },
                    onOpenItem = { openLibraryItem(it, null, -1) },
                )
            }

            Page.History -> Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                com.github.tvbox.osc.mobile.ui.library.HistoryScreen(
                    vm = libraryVm,
                    onBack = {
                        navForward = false
                        page = Page.Tabs
                    },
                    onOpenHistory = { item, flag, index -> openLibraryItem(item, flag, index) },
                )
            }
        }
        }

        // TMDB 全屏覆盖层：栈非空时盖在当前页上面（内层页面不 dispose，
        // 播放详情页进 TMDB 后返回，播放器原地继续播）
        AnimatedContent(
            targetState = tmdbStack.lastOrNull(),
            transitionSpec = {
                val forward = when {
                    targetState == null -> false
                    initialState == null -> true
                    else -> navForward
                }
                if (forward) {
                    slideInHorizontally { it } togetherWith slideOutHorizontally { -it / 4 }
                } else {
                    slideInHorizontally { -it / 4 } togetherWith slideOutHorizontally { it }
                }
            },
            label = "tmdbOverlay",
        ) { top ->
            if (top != null) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black),
                ) {
                    TmdbStackHost(
                        stack = tmdbStack,
                        onBack = popTmdb,
                        onOpenPerson = { personId -> tmdbStack = tmdbStack + TmdbRoute.Person(personId) },
                        onOpenSeason = { tvId, seasonNumber ->
                            tmdbStack = tmdbStack + TmdbRoute.Season(tvId, seasonNumber, null)
                        },
                        onOpenItem = { id, isMovie ->
                            // 猜你喜欢/人物作品：不带站源关联
                            navForward = true
                            tmdbStack = tmdbStack + TmdbRoute.Detail(id, isMovie, null)
                        },
                        onOpenEditMatch = { route -> tmdbEditMatchFor = route },
                        onPlayVod = { vodRef, meta ->
                            // 非内联模式：进 VOD 详情页（PeekPro Get.offNamedUntil 的等效）
                            scope.launch {
                                val item = VodItem(
                                    id = vodRef.vodId,
                                    name = vodRef.vodName ?: meta.title,
                                    pic = vodRef.pic ?: "",
                                    note = "",
                                    year = 0,
                                    type = "",
                                    area = "",
                                    sourceKey = vodRef.sourceKey ?: "",
                                    tag = "",
                                    action = null,
                                )
                                detailVm.openWithTmdb(
                                    item,
                                    detailVm.sourceNameOf(item.sourceKey),
                                    meta,
                                    onReady = {
                                        detailItem = item
                                        tmdbStack = emptyList()
                                        navForward = true
                                        page = Page.Detail
                                    },
                                    onError = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
                                )
                            }
                        },
                        onOpenPersonSheet = { personId, name -> personSheet = personId to name },
                    )
                }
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

    // 匹配失败弹窗（手动搜索/跳过）
    tmdbMatchFailed?.let { failed ->
        TmdbMatchFailedSheet(
            title = failed.title,
            sourceKey = failed.sourceKey,
            vodId = tmdbPendingItem?.id.orEmpty(),
            onDismiss = { tmdbMatchFailed = null },
            onSkip = {
                // 跳过：直接进 VOD 详情页（PeekPro _goToT4Detail）
                tmdbPendingItem?.let { openVodDetail(it) }
            },
            onMatched = { tmdbId, isMovie ->
                val item = tmdbPendingItem
                val vodRef = item?.let { TmdbVodRef(it.sourceKey, it.id, it.name, it.pic) }
                openTmdbDetail(tmdbId, isMovie, vodRef)
            },
        )
    }

    // 网络错误弹窗（重试/进入详情页）
    tmdbNetworkError?.let { error ->
        AlertDialog(
            onDismissRequest = { tmdbNetworkError = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("网络连接失败") },
            text = { Text("TMDB 服务暂时无法访问") },
            confirmButton = {
                TextButton(onClick = {
                    tmdbNetworkError = null
                    // 重试：重新走一次匹配链
                    val item = tmdbPendingItem
                    if (item != null) openItem(item)
                }) { Text("重试") }
            },
            dismissButton = {
                TextButton(onClick = {
                    tmdbNetworkError = null
                    tmdbPendingItem?.let { openVodDetail(it) }
                }) { Text("进入详情页") }
            },
        )
    }

    // 编辑匹配弹窗（TMDB 详情页）
    tmdbEditMatchFor?.let { route ->
        TmdbEditMatchSheet(
            defaultQuery = route.vodRef?.vodName ?: "",
            sourceKey = route.vodRef?.sourceKey,
            vodId = route.vodRef?.vodId ?: "",
            onDismiss = { tmdbEditMatchFor = null },
            onMatched = { tmdbId, isMovie ->
                tmdbEditMatchFor = null
                // PeekPro Get.off：编辑匹配后替换当前详情页
                tmdbStack = tmdbStack.dropLast(1) + TmdbRoute.Detail(tmdbId, isMovie, route.vodRef)
            },
        )
    }

    // 播放器「剧情」侧边面板：先收动画再卸载内容
    tmdbPlotPanel?.let { (plotId, plotIsMovie, plotTitle) ->
        com.github.tvbox.osc.mobile.ui.tmdb.TmdbPlotSidePanel(
            tmdbId = plotId,
            isMovie = plotIsMovie,
            title = plotTitle,
            visible = tmdbPlotVisible,
            onDismiss = { tmdbPlotVisible = false },
            onOpenPersonSheet = { personId, name -> personSheet = personId to name },
        )
    }
    LaunchedEffect(tmdbPlotVisible) {
        if (!tmdbPlotVisible) {
            kotlinx.coroutines.delay(180)
            tmdbPlotPanel = null
        }
    }

    // 人物弹窗（VOD 详情剧情 tab / TMDB 内联选集页点演员）
    personSheet?.let { (personId, name) ->
        TmdbPersonSheet(
            personId = personId,
            initialName = name,
            onDismiss = { personSheet = null },
            onOpenItem = { id, isMovie ->
                personSheet = null
                openTmdbDetail(id, isMovie, null)
            },
        )
    }
}

/** TMDB 栈渲染：栈顶页面 + 内联播放覆盖层 */
@Composable
private fun TmdbStackHost(
    stack: List<TmdbRoute>,
    onBack: () -> Unit,
    onOpenPerson: (Int) -> Unit,
    onOpenSeason: (Int, Int) -> Unit,
    onOpenItem: (Int, Boolean) -> Unit,
    onOpenEditMatch: (TmdbRoute.Detail) -> Unit,
    onPlayVod: (TmdbVodRef, TmdbPlayMeta) -> Unit,
    onOpenPersonSheet: (Int, String?) -> Unit,
) {
    val top = stack.lastOrNull() ?: return
    when (top) {
        is TmdbRoute.Person -> TmdbPersonScreen(
            personId = top.personId,
            onBack = onBack,
            onOpenItem = onOpenItem,
        )
        is TmdbRoute.Season -> TmdbSeasonScreen(
            tvId = top.tvId,
            seasonNumber = top.seasonNumber,
            tvName = top.tvName,
            onBack = onBack,
            onOpenPerson = onOpenPerson,
        )
        is TmdbRoute.Detail -> TmdbDetailWithPlay(
            route = top,
            onBack = onBack,
            onOpenPerson = onOpenPerson,
            onOpenSeason = onOpenSeason,
            onOpenItem = onOpenItem,
            onOpenEditMatch = onOpenEditMatch,
            onPlayVod = onPlayVod,
            onOpenPersonSheet = onOpenPersonSheet,
        )
    }
}

/** TMDB 详情页 + 内联播放（内联开关开启且有站源影片时） */
@Composable
private fun TmdbDetailWithPlay(
    route: TmdbRoute.Detail,
    onBack: () -> Unit,
    onOpenPerson: (Int) -> Unit,
    onOpenSeason: (Int, Int) -> Unit,
    onOpenItem: (Int, Boolean) -> Unit,
    onOpenEditMatch: (TmdbRoute.Detail) -> Unit,
    onPlayVod: (TmdbVodRef, TmdbPlayMeta) -> Unit,
    onOpenPersonSheet: (Int, String?) -> Unit,
) {
    val vm: TmdbDetailViewModel = viewModel(key = "tmdb_${route.tmdbId}")
    val state by vm.state.collectAsStateWithLifecycle()
    val inline by vm.inline.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val inlineMode = TmdbStore.inlinePlaybackActive && route.vodRef != null
    var episodeSheetOpen by remember { mutableStateOf(false) }

    // 内联模式：进入即预加载 VOD 详情
    LaunchedEffect(route.tmdbId, inlineMode) {
        if (inlineMode) vm.loadInlineVod()
    }

    val session = remember(context, route.tmdbId) {
        if (inlineMode) com.github.tvbox.osc.mobile.ui.player.PlayerSession(context) else null
    }
    DisposableEffect(session) {
        onDispose { session?.release() }
    }

    fun doPlay() {
        val ref = route.vodRef ?: run {
            Toast.makeText(context, "没有关联的站源影片", Toast.LENGTH_SHORT).show()
            return
        }
        // 保存匹配（含 logo），下次点开直接进 TMDB 详情
        TmdbStore.saveMatch(
            ref.sourceKey, ref.vodId,
            TmdbStore.SavedMatch(
                tmdbId = route.tmdbId,
                isMovie = route.isMovie,
                title = state.title,
                posterPath = state.posterPath,
                logoPath = state.logoPath,
            ),
        )
        if (!inlineMode || session == null) {
            onPlayVod(
                ref,
                TmdbPlayMeta(
                    tmdbId = route.tmdbId,
                    isMovie = route.isMovie,
                    title = state.title,
                    posterPath = state.posterPath,
                    logoPath = state.logoPath,
                    overview = state.overview,
                    rating = state.vote,
                    year = state.date?.take(4),
                    genres = (state.movie?.genres ?: state.tv?.genres).orEmpty().take(3).joinToString(" / ") { it.name },
                ),
            )
            return
        }
        // 内联播放：解析当前集并直接在页面内起播
        val current = inline.sources.getOrNull(inline.sourceIndex)
        val episode = current?.episodes?.getOrNull(inline.episodeIndex)
        if (episode == null) {
            Toast.makeText(context, "站源影片还没有加载好", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            val request = vm.resolvePlay(ref.sourceKey, current.flag, episode.url)
            if (request == null) {
                Toast.makeText(context, "解析播放地址失败", Toast.LENGTH_SHORT).show()
            } else {
                session.play(request.copy(title = "${state.title} · ${episode.name}"))
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        TmdbDetailScreen(
            tmdbId = route.tmdbId,
            isMovie = route.isMovie,
            vodRef = route.vodRef,
            onBack = onBack,
            onPlay = ::doPlay,
            onOpenPerson = onOpenPerson,
            onOpenSeason = onOpenSeason,
            onOpenItem = onOpenItem,
            onOpenEditMatch = { onOpenEditMatch(route) },
            inlineCanShowEpisodes = inlineMode && inline.sources.isNotEmpty(),
            onInlineEpisodeClick = { episodeSheetOpen = true },
        )

        // 内联播放器：全屏覆盖，返回键退回详情
        if (inlineMode && session != null) {
            val playing = session.playState != xyz.doikki.videoplayer.player.VideoView.STATE_IDLE
            if (playing) {
                com.github.tvbox.osc.mobile.ui.player.PlayerHost(
                    session = session,
                    fullscreen = true,
                    poster = TmdbApi.getImageUrl(state.posterPath, "w500"),
                    resolving = false,
                    canPlay = inline.sources.isNotEmpty(),
                    sources = inline.sources,
                    sourceIndex = inline.sourceIndex,
                    episodes = inline.sources.getOrNull(inline.sourceIndex)?.episodes
                        ?.mapIndexed { index, ep -> index to ep }.orEmpty(),
                    episodeIndex = inline.episodeIndex,
                    episodeName = inline.sources.getOrNull(inline.sourceIndex)
                        ?.episodes?.getOrNull(inline.episodeIndex)?.name.orEmpty(),
                    title = state.title,
                    meta = "",
                    hasPrev = inline.episodeIndex > 0,
                    hasNext = inline.episodeIndex < (inline.sources.getOrNull(inline.sourceIndex)?.episodes?.size ?: 0) - 1,
                    onPlay = { doPlay() },
                    onBack = { session.stopForSwitch() },
                    onPrev = {
                        if (inline.episodeIndex > 0) {
                            vm.selectInlineEpisode(inline.episodeIndex - 1)
                            scope.launch {
                                val src = inline.sources[inline.sourceIndex]
                                val ep = src.episodes[inline.episodeIndex - 1]
                                vm.resolvePlay(route.vodRef?.sourceKey, src.flag, ep.url)?.let {
                                    session.play(it.copy(title = "${state.title} · ${ep.name}"))
                                }
                            }
                        }
                    },
                    onNext = {
                        val src = inline.sources.getOrNull(inline.sourceIndex)
                        if (src != null && inline.episodeIndex < src.episodes.size - 1) {
                            vm.selectInlineEpisode(inline.episodeIndex + 1)
                            scope.launch {
                                val ep = src.episodes[inline.episodeIndex + 1]
                                vm.resolvePlay(route.vodRef?.sourceKey, src.flag, ep.url)?.let {
                                    session.play(it.copy(title = "${state.title} · ${ep.name}"))
                                }
                            }
                        }
                    },
                    onToggleFullscreen = {},
                    onToggleOrientation = {},
                    onSelectSource = vm::selectInlineSource,
                    onSelectEpisode = { index ->
                        vm.selectInlineEpisode(index)
                        scope.launch {
                            val src = inline.sources.getOrNull(inline.sourceIndex)
                            val ep = src?.episodes?.getOrNull(index)
                            if (src != null && ep != null) {
                                vm.resolvePlay(route.vodRef?.sourceKey, src.flag, ep.url)?.let {
                                    session.play(it.copy(title = "${state.title} · ${ep.name}"))
                                }
                            }
                        }
                    },
                    tmdbLogoUrl = TmdbApi.getImageUrl(state.logoPath, "original"),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // 内联选集面板
        if (episodeSheetOpen && inlineMode) {
            InlineEpisodeSheet(
                inline = inline,
                onSelectSource = vm::selectInlineSource,
                onSelectEpisode = { index ->
                    vm.selectInlineEpisode(index)
                    episodeSheetOpen = false
                    scope.launch {
                        val src = inline.sources.getOrNull(inline.sourceIndex)
                        val ep = src?.episodes?.getOrNull(index)
                        if (src != null && ep != null) {
                            vm.resolvePlay(route.vodRef?.sourceKey, src.flag, ep.url)?.let {
                                session?.play(it.copy(title = "${state.title} · ${ep.name}"))
                            }
                        }
                    }
                },
                onDismiss = { episodeSheetOpen = false },
            )
        }
    }
}

/** TMDB 页内选集面板：磨砂深色底，线路 chips + 集数网格 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun InlineEpisodeSheet(
    inline: com.github.tvbox.osc.mobile.ui.tmdb.InlineVodState,
    onSelectSource: (Int) -> Unit,
    onSelectEpisode: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        dragHandle = null,
        containerColor = Color(0xE616181D),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .height(460.dp)
                .padding(horizontal = 16.dp),
        ) {
            Text(
                "选集",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(vertical = 12.dp),
            )
            if (inline.sources.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    inline.sources.forEachIndexed { index, src ->
                        val selected = index == inline.sourceIndex
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
                                .clickable { onSelectSource(index) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                src.flag.ifBlank { "线路${index + 1}" },
                                color = if (selected) Color.White else Color.White.copy(alpha = 0.7f),
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
            }
            val current = inline.sources.getOrNull(inline.sourceIndex)
            androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(4),
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
            ) {
                items(current?.episodes?.size ?: 0) { index ->
                    val selected = index == inline.episodeIndex
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) Color.White.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.08f))
                            .clickable { onSelectEpisode(index) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            current?.episodes?.get(index)?.name.orEmpty().ifBlank { "第${index + 1}集" },
                            color = if (selected) Color.White else Color.White.copy(alpha = 0.8f),
                            fontSize = 13.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** 传给 VOD 详情页的 TMDB 元数据 */
data class TmdbPlayMeta(
    val tmdbId: Int,
    val isMovie: Boolean,
    val title: String,
    val posterPath: String?,
    val logoPath: String?,
    val overview: String?,
    val rating: Double?,
    val year: String?,
    val genres: String,
)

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
