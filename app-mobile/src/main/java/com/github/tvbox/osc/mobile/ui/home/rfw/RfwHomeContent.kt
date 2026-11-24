package com.github.tvbox.osc.mobile.ui.home.rfw

import android.app.Activity
import android.content.res.Resources
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.WindowCompat
import com.github.tvbox.osc.mobile.data.HomeUiState
import com.github.tvbox.osc.mobile.data.VodItem
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.launch

/** 主题能触发的动作，宿主实现（与 PeekCustomHomeHost 的回调一一对应） */
data class RfwHomeCallbacks(
    val onOpenApi: () -> Unit = {},
    val onOpenSitePicker: () -> Unit = {},
    val onOpenCategoryPicker: () -> Unit = {},
    val onOpenFilterPicker: (String) -> Unit = {},
    val onSelectCategory: (String) -> Unit = {},
    val onSelectFilter: (String, String) -> Unit = { _, _ -> },
    val onToggleFilters: () -> Unit = {},
    val onCycleStyle: () -> Unit = {},
    val onShowStylePicker: () -> Unit = {},
    val onShowNativeAppBar: () -> Unit = {},
    val onLoadMore: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onOpenItem: (VodItem) -> Unit = {},
    val onLongPressItem: (VodItem) -> Unit = {},
    val onFolderBack: () -> Unit = {},
    val onSearch: () -> Unit = {},
    val onPush: () -> Unit = {},
    val onHistory: () -> Unit = {},
    val onFavorite: () -> Unit = {},
)

/** 编译后的主题：解析一次，数据变化只重新求值 */
class RfwCompiledTheme(val theme: RfwTheme, val runtime: RfwRuntime, val topBackdrop: Long?) {
    companion object {
        fun compile(theme: RfwTheme): RfwCompiledTheme? = runCatching {
            val source = normalize(theme.source)
            val library = RfwParser(source).parseLibrary()
            if (library.root == null) return null
            RfwCompiledTheme(theme, RfwRuntime(listOf(library)), RfwHomeData.sourceTopBackdropColor(source))
        }.getOrNull()

        fun normalize(source: String) = source.replaceFirst("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n')
    }
}

/** _handleEvent */
private fun dispatch(event: RfwEvent, state: HomeUiState, callbacks: RfwHomeCallbacks, openRecommend: (Int) -> Unit) {
    val args = event.arguments
    fun index(): Int? = RfwValues.strictLong(args["index"])?.toInt()
    when (event.name) {
        "showNativeAppBar" -> callbacks.onShowNativeAppBar()
        "selectType" -> (args["typeId"] as? String)?.let(callbacks.onSelectCategory)
        "selectFilter" -> {
            val key = args["key"] as? String
            val value = args["value"] as? String
            if (key != null && value != null) callbacks.onSelectFilter(key, value)
        }
        "toggleFilters" -> callbacks.onToggleFilters()
        "showCategoryPicker" -> callbacks.onOpenCategoryPicker()
        "showFilterPicker" -> (args["key"] as? String)?.let(callbacks.onOpenFilterPicker)
        "cycleDisplayStyle" -> callbacks.onCycleStyle()
        "showDisplayStylePicker" -> callbacks.onShowStylePicker()
        "openSearch" -> callbacks.onSearch()
        "openPush" -> callbacks.onPush()
        "openHistory" -> callbacks.onHistory()
        "openFavorite" -> callbacks.onFavorite()
        "showSourcePicker" -> callbacks.onOpenSitePicker()
        "showApiConfigPicker" -> callbacks.onOpenApi()
        "openItem" -> index()?.let { state.items.getOrNull(it) }?.let(callbacks.onOpenItem)
        "openRecommend" -> index()?.let(openRecommend)
        "longPressItem" -> index()?.let { state.items.getOrNull(it) }?.let(callbacks.onLongPressItem)
        "refresh" -> callbacks.onRefresh()
        "loadMore" -> callbacks.onLoadMore()
        "navigateBack" -> callbacks.onFolderBack()
    }
}

private fun Color.argb(): Long = toArgb().toLong() and 0xFFFFFFFFL

/**
 * PeekCustomHomeSystemUiStyle：顶部/底部系统栏背后的颜色，决定状态栏和导航栏图标深浅
 * （亮度 > 0.46 用深色图标）。
 */
private data class SystemUiStyle(val top: Color, val bottom: Color) {
    val darkStatusIcons: Boolean get() = top.luminance() > 0.46f
    val darkNavIcons: Boolean get() = bottom.luminance() > 0.46f
}

private fun blendBackdrop(foreground: Color?, background: Color): Color =
    if (foreground == null || foreground.alpha == 0f) background else foreground.compositeOver(background)

/**
 * 用 .rfwtxt 主题渲染首页（PeekCustomHomeHost 的 Compose 版本）。
 * 主题根节点铺满整屏（含状态栏、导航条下方），由 PeekStickyGrid 自己避让系统栏。
 */
/** 宿主选项：首页正常使用时全默认；DIY 预览会关掉系统栏接管、模拟安全区、打开检查模式 */
data class RfwHostOptions(
    /** 规则里锁定的显示样式 */
    val lockedStyle: String? = null,
    val barIcons: RfwBarIcons = RfwBarIcons.Auto,
    /** 是否接管状态栏/导航栏图标深浅 */
    val controlSystemBars: Boolean = true,
    /** 预览时模拟的系统栏安全区（逻辑像素），空则用真实值 */
    val viewPadding: REdges? = null,
    /** 检查模式：点元素回调它，不再触发主题事件 */
    val inspector: ((RfwElement) -> Unit)? = null,
    /** 让开横屏侧边导航栏 */
    val avoidNavRail: Boolean = true,
    /** 缩略图用的小尺寸渲染：逻辑尺寸不变，按比例降低像素密度 */
    val renderScale: Float = 1f,
    /** 允许为轮播去 TMDB 查素材（预览、录缩略图时关掉，免得白跑网络） */
    val allowTmdb: Boolean = true,
)

@Composable
fun RfwHomeContent(
    compiled: RfwCompiledTheme,
    state: HomeUiState,
    callbacks: RfwHomeCallbacks,
    modifier: Modifier = Modifier,
    options: RfwHostOptions = RfwHostOptions(),
) {
    val rail = if (options.avoidNavRail) com.github.tvbox.osc.mobile.ui.adaptive.LocalNavRailInset.current else 0.dp
    val endRail = if (options.avoidNavRail) com.github.tvbox.osc.mobile.ui.adaptive.LocalNavRailEndInset.current else 0.dp
    val hosted = if (rail > 0.dp || endRail > 0.dp) modifier.padding(start = rail, end = endRail) else modifier
    val effectiveState = options.lockedStyle
        ?.let { com.github.tvbox.osc.mobile.data.ListDisplayStyle.entries.firstOrNull { s -> s.key == it } }
        ?.let { state.copy(displayStyle = it) } ?: state
    // Flutter 的逻辑像素 = 系统 devicePixelRatio，且 PeekPro 把 textScaler 固定成 1.0。
    // 壳子的 KoreplayTheme 按短边 360dp 自适应改过密度（本机 3.33 vs 系统 3.0），
    // 不还原的话主题里所有写死的尺寸都会被放大约 11%。
    val systemDensity = remember(options.renderScale) {
        Density(Resources.getSystem().displayMetrics.density * options.renderScale, 1f)
    }
    val viewConfiguration = LocalViewConfiguration.current
    val flutterGestures = remember(viewConfiguration, systemDensity) { flutterViewConfiguration(viewConfiguration, systemDensity) }
    CompositionLocalProvider(
        LocalDensity provides systemDensity,
        LocalViewConfiguration provides flutterGestures,
        LocalRfwInspector provides options.inspector,
    ) {
        RfwHomeContentInner(compiled, effectiveState, callbacks, hosted, options)
    }
}

@Composable
private fun RfwHomeContentInner(
    compiled: RfwCompiledTheme,
    state: HomeUiState,
    callbacks: RfwHomeCallbacks,
    modifier: Modifier,
    options: RfwHostOptions,
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val currentState by rememberUpdatedState(state)
    val currentCallbacks by rememberUpdatedState(callbacks)

    // 沉浸取色
    var immersive by remember(compiled) { mutableStateOf(RfwImmersive()) }
    var paletteRequest by remember { mutableStateOf(0) }

    // 轮播的 TMDB 素材：TMDB 集成和自动刮削都开着、而且主题里用到了 TMDB 字段才去查
    val tmdbFlags = RfwTmdbFlags.read()
    val themeUsesTmdb = remember(compiled) { RfwTmdbFlags.usedBy(compiled.theme.source) }
    val tmdbActive = tmdbFlags.enabled && options.allowTmdb && themeUsesTmdb
    var tmdbArt by remember(compiled) { mutableStateOf<Map<String, RfwTmdbArt>>(emptyMap()) }
    fun heroImage(vod: com.github.tvbox.osc.mobile.data.VodItem): String =
        tmdbArt[vod.id]?.hero?.takeIf { it.isNotBlank() } ?: vod.pic

    fun setImmersiveIndex(index: Int, force: Boolean = false) {
        val recommend = currentState.recommend
        if (recommend.isEmpty()) return
        val safe = index.coerceIn(0, recommend.size - 1)
        val url = heroImage(recommend[safe])
        if (safe != immersive.index || url != immersive.imageUrl || force) {
            immersive = immersive.copy(index = safe, imageUrl = url)
        }
        if (url.isBlank()) return
        val request = ++paletteRequest
        scope.launch {
            val colors = RfwPalette.extract(context, url)
            if (request == paletteRequest) immersive = immersive.copy(colors = colors)
            listOf(safe - 1, safe + 1).forEach { n ->
                recommend.getOrNull(n)?.let(::heroImage)?.takeIf { it.isNotBlank() }?.let { launch { RfwPalette.extract(context, it) } }
            }
        }
    }
    LaunchedEffect(compiled, state.recommend) {
        if (state.recommend.isEmpty()) {
            if (immersive.imageUrl.isNotEmpty()) {
                paletteRequest++
                immersive = immersive.copy(index = 0, imageUrl = "")
            }
        } else {
            setImmersiveIndex(immersive.index.coerceIn(0, state.recommend.size - 1), force = true)
        }
    }
    // 素材是异步到的：主视觉换成 TMDB 横图后重新取色
    LaunchedEffect(tmdbArt) {
        val vod = state.recommend.getOrNull(immersive.index) ?: return@LaunchedEffect
        val url = heroImage(vod)
        if (url.isNotBlank() && url != immersive.imageUrl) setImmersiveIndex(immersive.index, force = true)
    }
    LaunchedEffect(compiled, state.recommend, state.sourceKey, tmdbActive) {
        if (!tmdbActive || state.recommend.isEmpty()) {
            tmdbArt = emptyMap()
            return@LaunchedEffect
        }
        val sourceKey = state.sourceKey
        tmdbArt = state.recommend.mapNotNull { vod -> RfwTmdbArtStore.cached(vod, sourceKey)?.let { vod.id to it } }.toMap()
        RfwTmdbArtStore.load(sourceKey, state.recommend) { vod, art -> tmdbArt = tmdbArt + (vod.id to art) }
    }

    val schemeColors = RfwSchemeColors(
        primary = scheme.primary.argb(),
        onPrimary = scheme.onPrimary.argb(),
        primaryContainer = scheme.primaryContainer.argb(),
        onPrimaryContainer = scheme.onPrimaryContainer.argb(),
        surface = scheme.surface.argb(),
        surfaceContainer = scheme.surfaceContainer.argb(),
        surfaceContainerHigh = scheme.surfaceContainerHigh.argb(),
        onSurface = scheme.onSurface.argb(),
        onSurfaceVariant = scheme.onSurfaceVariant.argb(),
        outlineVariant = scheme.outlineVariant.argb(),
    )

    // 系统栏图标
    val topBackdrop = compiled.topBackdrop?.let { Color(it.toInt()) }
    val uiStyle = if (state.recommend.isEmpty()) {
        SystemUiStyle(
            top = blendBackdrop(topBackdrop, scheme.primary.copy(alpha = 0.18f).compositeOver(scheme.surface)),
            bottom = scheme.surfaceContainerHigh.copy(alpha = 0.56f).compositeOver(scheme.surface),
        )
    } else {
        val primary = Color(immersive.colors[0].toInt())
        val secondary = Color(immersive.colors[1].toInt())
        val background = Color(immersive.colors[2].toInt())
        val topBase = secondary.copy(alpha = 0.24f).compositeOver(background)
        SystemUiStyle(
            top = blendBackdrop(topBackdrop, primary.copy(alpha = 0.22f).compositeOver(topBase)),
            bottom = secondary.copy(alpha = 0.12f).compositeOver(background),
        )
    }
    val view = LocalView.current
    val darkStatus = when (options.barIcons) {
        RfwBarIcons.Auto -> uiStyle.darkStatusIcons
        RfwBarIcons.Dark -> true
        RfwBarIcons.Light -> false
    }
    val darkNav = when (options.barIcons) {
        RfwBarIcons.Auto -> uiStyle.darkNavIcons
        RfwBarIcons.Dark -> true
        RfwBarIcons.Light -> false
    }
    DisposableEffect(darkStatus, darkNav, view, options.controlSystemBars) {
        if (!options.controlSystemBars) return@DisposableEffect onDispose {}
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val previousStatus = controller?.isAppearanceLightStatusBars
        val previousNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = darkStatus
        controller?.isAppearanceLightNavigationBars = darkNav
        onDispose {
            if (previousStatus != null) controller.isAppearanceLightStatusBars = previousStatus
            if (previousNav != null) controller.isAppearanceLightNavigationBars = previousNav
        }
    }

    // MediaQuery
    val layoutDirection = LocalLayoutDirection.current
    val status = WindowInsets.statusBars
    val nav = WindowInsets.navigationBars
    val sys = WindowInsets.systemBars
    val realPadding = with(density) {
        REdges(
            sys.getLeft(this, layoutDirection) / density.density,
            status.getTop(this) / density.density,
            sys.getRight(this, layoutDirection) / density.density,
            nav.getBottom(this) / density.density,
        )
    }
    val viewPadding = options.viewPadding ?: realPadding

    val gridState = rememberLazyListState()
    val hazeState = rememberHazeState()
    val textDefaults = remember(scheme.onSurface) { materialBodyMedium(scheme.onSurface) }
    val iconDefaults = remember(scheme.surface) {
        RfwIconTheme(if (scheme.surface.luminance() < 0.5f) Color.White else Color(0xDD000000))
    }

    BoxWithConstraints(modifier, propagateMinConstraints = true) {
        val width = maxWidth.value.toDouble()
        val height = maxHeight.value.toDouble()
        val data = remember(state, immersive, schemeColors, width, height, compiled, tmdbArt, tmdbFlags) {
            mapOf("home" to RfwHomeData.build(state, compiled.theme.name, width, height, immersive, schemeColors, tmdbArt, tmdbFlags))
        }
        val root = remember(compiled, data) {
            runCatching { compiled.runtime.render(data = data) }.getOrNull()
        }
        var loadMoreRequestedForPage by remember { mutableStateOf<Int?>(null) }
        LaunchedEffect(state.page, state.listPhase) { loadMoreRequestedForPage = null }

        CompositionLocalProvider(
            LocalRfwEvents provides { event ->
                dispatch(event, currentState, currentCallbacks) { index ->
                    currentState.recommend.getOrNull(index)?.let(currentCallbacks.onOpenItem)
                }
            },
            LocalRfwText provides textDefaults,
            LocalRfwIconTheme provides iconDefaults,
            LocalRfwViewPadding provides viewPadding,
            LocalRfwMediaPadding provides viewPadding,
            LocalRfwPeekHost provides RfwPeekHost(
                onOpenRecommend = { index -> currentState.recommend.getOrNull(index)?.let(currentCallbacks.onOpenItem) },
                onImmersivePage = { index -> setImmersiveIndex(index) },
                placeholderColor = scheme.surfaceContainerHigh,
                onSurfaceVariant = scheme.onSurfaceVariant,
                hazeState = hazeState,
            ),
            LocalRfwScrollHost provides RfwScrollHost(
                gridState = gridState,
                onNearEnd = {
                    val s = currentState
                    if (!s.loadingMore && s.listPhase == com.github.tvbox.osc.mobile.data.LoadPhase.Ready &&
                        s.page < s.pageCount && loadMoreRequestedForPage != s.page
                    ) {
                        loadMoreRequestedForPage = s.page
                        currentCallbacks.onLoadMore()
                    }
                },
            ),
        ) {
            if (root == null) {
                FProxy(Modifier.background(scheme.surface), null)
            } else {
                RfwNode(root, Modifier.hazeSource(hazeState))
            }
        }
    }
}
