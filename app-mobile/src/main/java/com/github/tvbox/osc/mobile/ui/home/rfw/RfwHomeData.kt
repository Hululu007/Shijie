package com.github.tvbox.osc.mobile.ui.home.rfw

import com.github.tvbox.osc.mobile.data.HomeUiState
import com.github.tvbox.osc.mobile.data.LoadPhase
import com.github.tvbox.osc.mobile.data.VodItem

/**
 * 沉浸取色状态：当前轮播下标、主视觉图、四色（ARGB：primary / secondary / background / accent）。
 * 默认值与 PeekPro `_PeekCustomHomeHostState` 初始值一致。
 */
data class RfwImmersive(
    val index: Int = 0,
    val imageUrl: String = "",
    val colors: List<Long> = DEFAULT_COLORS,
) {
    companion object {
        val DEFAULT_COLORS = listOf(0xFF263238L, 0xFF182126L, 0xFF080C0FL, 0xFFC9D3DCL)
    }
}

/** Material 3 配色（ARGB），对应 data.home.theme */
data class RfwSchemeColors(
    val primary: Long,
    val onPrimary: Long,
    val primaryContainer: Long,
    val onPrimaryContainer: Long,
    val surface: Long,
    val surfaceContainer: Long,
    val surfaceContainerHigh: Long,
    val onSurface: Long,
    val onSurfaceVariant: Long,
    val outlineVariant: Long,
) {
    companion object {
        /** M3 baseline light，测试和兜底用 */
        val Baseline = RfwSchemeColors(
            0xFF6750A4, 0xFFFFFFFF, 0xFFEADDFF, 0xFF21005D, 0xFFFEF7FF,
            0xFFF3EDF7, 0xFFECE6F0, 0xFF1D1B20, 0xFF49454F, 0xFFCAC4D0,
        )
    }
}

/**
 * HomeUiState → 主题的 data.home。
 *
 * 逐字段移植 PeekPro `_buildHomeData`：字段名、类型（Dart int ↔ Long、double ↔ Double）、
 * 断点（600/800/1200）、比例（wideListRatio 3.6/6/8、textListRatio 4.7/9/14）、
 * 吸顶高度公式都保持一致 —— 主题里大量 switch 和尺寸是按这些值写的。
 */
object RfwHomeData {

    /** Flutter Icons 的码位（MaterialIcons 字体） */
    val ICONS: Map<String, Long> = linkedMapOf(
        "back" to 0xe092L,
        "filter" to 0xf068L,
        "layout" to 0xf0d7L,
        "refresh" to 0xe514L,
        "topBar" to 0xf4c0L,
        "search" to 0xe567L,
        "push" to 0xe053L,
        "history" to 0xe314L,
        "favorite" to 0xe25cL,
        "source" to 0xf01faL,
        "api" to 0xf0616L,
        "expand" to 0xf82bL,
        "open" to 0xf63bL,
        "play" to 0xe4cbL,
    )

    fun gridColumnsFor(width: Double): Int = when {
        width >= 1200 -> 6
        width >= 800 -> 5
        width >= 600 -> 4
        else -> 3
    }

    fun build(
        state: HomeUiState,
        layoutName: String,
        viewportWidth: Double,
        viewportHeight: Double,
        immersive: RfwImmersive,
        scheme: RfwSchemeColors,
        art: Map<String, RfwTmdbArt> = emptyMap(),
        tmdb: RfwTmdbFlags = RfwTmdbFlags(),
    ): Map<String, Any?> {
        val width = viewportWidth
        val height = viewportHeight
        val gridColumns = gridColumnsFor(width)
        val filterGroups = state.filters
        val visibleFilterGroupCount = filterGroups.size.coerceIn(1, 4)
        val filterPanelHeight = (filterGroups.size.coerceIn(1, 4) * 39 + 8).toDouble()
        val immersiveFilterPanelHeight =
            visibleFilterGroupCount * (if (gridColumns == 3) 28.0 else 26.0) + (if (gridColumns == 3) 8.0 else 4.0)
        val immersiveFilterHeaderSpacing = if (gridColumns == 3) 16.0 else 15.0
        val filterHeaderSpacing = if (gridColumns == 3) 16.0 else 19.0
        val showFilterPanel = state.showFilters && filterGroups.isNotEmpty()
        val recommend = state.recommend
        val activeRecommendIndex = if (recommend.isEmpty()) 0 else immersive.index.coerceIn(0, recommend.size - 1)
        val activeRecommend = recommend.getOrNull(activeRecommendIndex)

        // listData：PeekPro 在 Loading / Error 时 listData 为 null
        val listReady = state.listPhase == LoadPhase.Ready || state.listPhase == LoadPhase.Empty
        val items = if (listReady) state.items else emptyList()
        val page = if (listReady) state.page else 0
        val pageCount = if (listReady) state.pageCount else 0
        val total = if (listReady) items.size else 0

        val siteNames = state.sites.associate { it.key to it.name }

        fun item(v: VodItem, index: Int): Map<String, Any?> {
            val tmdbArt = art[v.id]
            return linkedMapOf(
                "index" to index.toLong(),
                "immersiveSelected" to (index == immersive.index),
                "indexLabel" to "${index + 1}",
                "rankLabel" to (index + 1).toString().padStart(2, '0'),
                "id" to v.id,
                "name" to v.name,
                "titleLogo" to tmdbArt?.logo.orEmpty(),
                "pic" to v.pic,
                "remarks" to v.note,
                "year" to (if (v.year > 0) v.year.toString() else v.yearText),
                "typeName" to v.type,
                "sourceName" to (siteNames[v.sourceKey] ?: ""),
                "sourceKey" to v.sourceKey,
                "sourceType" to 0L,
                "style" to linkedMapOf(
                    "type" to (v.style?.type ?: "rect"),
                    "ratio" to (v.style?.ratio?.toDouble() ?: 0.75),
                ),
                "vodTag" to v.tag,
                "action" to (v.action ?: ""),
                "radarTrackIndex" to -1L,
                "radarEpisodeName" to "",
                "radarPlaySourceName" to "",
                // ---- TMDB 素材（只有推荐项会查；data.home.tmdb.enabled 为 false 或还没查到时都是空串 / false）
                // tmdb：这一项素材已到齐；titleLogo：标题 logo（透明 png）；backdrop：横图；tmdbPoster：竖版海报；
                // tmdbYear / genres / rating / runtime：年份、类型、评分、时长或集数；tagline：宣传语；overview：简介；
                // subtitle：副标题，有宣传语用宣传语，没有就用简介。图片地址都已拼好，直接给 T4Image(url: ...)。
                // 主题里只要写到 .tmdb / .titleLogo / .tmdbPoster / .tmdbYear / .backdrop 任意一个，壳子才会去查，
                // 并把沉浸取色的主视觉（data.home.immersive.imageUrl）换成 TMDB 横图。
                "tmdb" to (tmdbArt != null),
                "backdrop" to tmdbArt?.backdrop.orEmpty(),
                "tmdbPoster" to tmdbArt?.poster.orEmpty(),
                "tmdbYear" to tmdbArt?.year.orEmpty(),
                "tmdbType" to (tmdbArt?.let { if (it.isMovie) "电影" else "剧集" }.orEmpty()),
                "rating" to tmdbArt?.rating.orEmpty(),
                "genres" to tmdbArt?.genres.orEmpty(),
                "runtime" to tmdbArt?.runtime.orEmpty(),
                "tagline" to tmdbArt?.tagline.orEmpty(),
                "overview" to tmdbArt?.overview.orEmpty(),
                "subtitle" to (tmdbArt?.let { it.tagline.ifBlank { it.overview } }.orEmpty()),
            )
        }

        fun filterGroup(groupIndex: Int): Map<String, Any?> {
            val group = filterGroups[groupIndex]
            val selected = state.selectedFilters[group.key]
            return linkedMapOf(
                "key" to group.key,
                "name" to group.name,
                "selectedValue" to (selected ?: ""),
                "canExpand" to (group.options.size > 5),
                "options" to group.options.map { option ->
                    linkedMapOf(
                        "filterKey" to group.key,
                        "name" to option.name,
                        "value" to option.value,
                        "selected" to (selected == option.value),
                    )
                },
            )
        }

        val activeMap: Map<String, Any?> = if (activeRecommend == null) {
            linkedMapOf(
                "index" to 0L,
                "indexLabel" to "1",
                "rankLabel" to "01",
                "id" to "",
                "name" to "",
                "pic" to "",
                "remarks" to "",
                "year" to "",
                "typeName" to "",
                "titleLogo" to "",
                "tmdb" to false,
                "backdrop" to "",
                "tmdbPoster" to "",
                "tmdbYear" to "",
                "tmdbType" to "",
                "rating" to "",
                "genres" to "",
                "runtime" to "",
                "tagline" to "",
                "overview" to "",
                "subtitle" to "",
            )
        } else item(activeRecommend, activeRecommendIndex)

        return linkedMapOf(
            "contractVersion" to 1L,
            "layoutName" to layoutName,
            "viewportWidth" to width,
            "viewportHeight" to height,
            "isLandscape" to (width > height),
            "source" to linkedMapOf(
                "name" to state.sourceName.ifEmpty { "T4" },
                "key" to state.sourceKey,
                "type" to 0L,
            ),
            "home" to linkedMapOf(
                "type" to 0L,
                "hikerSkipEr" to false,
                "recommend" to recommend.mapIndexed { i, v -> item(v, i) },
            ),
            // 壳子的 TMDB 开关：integration = TMDB 集成，autoScrape = 自动刮削，configured = 已配 Token；
            // enabled = 三个都满足，主题一般只判断它：switch data.home.tmdb.enabled { true: ..., false: ... }
            "tmdb" to linkedMapOf(
                "enabled" to tmdb.enabled,
                "integration" to tmdb.integration,
                "autoScrape" to tmdb.autoScrape,
                "configured" to tmdb.configured,
            ),
            "classes" to state.classes.map {
                linkedMapOf(
                    "typeId" to it.id,
                    "typeName" to it.name,
                    "selected" to (it.id == state.selectedTypeId),
                )
            },
            "classCount" to state.classes.size.toLong(),
            "hasManyClasses" to (state.classes.size > 5),
            "selectedTypeId" to state.selectedTypeId,
            "filters" to filterGroups.indices.map(::filterGroup),
            "visibleFilters" to filterGroups.indices.take(visibleFilterGroupCount).map(::filterGroup),
            "showFilters" to showFilterPanel,
            "hasFilters" to filterGroups.isNotEmpty(),
            "filterPanelHeight" to filterPanelHeight,
            "immersiveFilterPanelHeight" to immersiveFilterPanelHeight,
            "immersiveStickyHeaderHeight" to
                54.0 + (if (showFilterPanel) immersiveFilterPanelHeight + immersiveFilterHeaderSpacing else 0.0),
            "stickyHeaderHeight" to 54.0 + (if (showFilterPanel) filterPanelHeight + filterHeaderSpacing else 0.0),
            "displayStyle" to state.displayStyle.key,
            "gridColumns" to gridColumns.toLong(),
            "largeGridColumns" to (if (gridColumns > 2) gridColumns - 1 else 2).toLong(),
            "bannerColumns" to (if (width >= 900) 3L else 2L),
            "wideListRatio" to when {
                width >= 900 -> 8.0
                width >= 600 -> 6.0
                else -> 3.6
            },
            "textListRatio" to when {
                width >= 900 -> 14.0
                width >= 600 -> 9.0
                else -> 4.7
            },
            "heroHeight" to (if (width >= 900) 300.0 else 220.0),
            "loading" to (state.listPhase == LoadPhase.Loading),
            "errorMessage" to (if (state.listPhase == LoadPhase.Error) state.listMessage else ""),
            "canNavigateBack" to state.canGoBack,
            "page" to page.toLong(),
            "pageLabel" to "$page",
            "pagecount" to pageCount.toLong(),
            "limit" to (if (listReady) items.size.toLong() else 0L),
            "total" to total.toLong(),
            "totalLabel" to "$total",
            "hasMore" to (listReady && page < pageCount),
            "items" to items.mapIndexed { i, v -> item(v, i) },
            "hasRecommend" to recommend.isNotEmpty(),
            "immersive" to linkedMapOf(
                "enabled" to (activeRecommend != null),
                "index" to immersive.index.toLong(),
                "imageUrl" to immersive.imageUrl,
                "primaryColor" to immersive.colors[0],
                "secondaryColor" to immersive.colors[1],
                "backgroundColor" to immersive.colors[2],
                // 明亮点缀色：从画面里挑的亮色，深色背景上清晰可读，适合强调条 / 指示器 / 小图标
                "accentColor" to immersive.colors.getOrElse(3) { RfwImmersive.DEFAULT_COLORS[3] },
                "active" to activeMap,
            ),
            "theme" to linkedMapOf(
                "primary" to scheme.primary,
                "onPrimary" to scheme.onPrimary,
                "primaryContainer" to scheme.primaryContainer,
                "onPrimaryContainer" to scheme.onPrimaryContainer,
                "surface" to scheme.surface,
                "surfaceContainer" to scheme.surfaceContainer,
                "surfaceContainerHigh" to scheme.surfaceContainerHigh,
                "onSurface" to scheme.onSurface,
                "onSurfaceVariant" to scheme.onSurfaceVariant,
                "outlineVariant" to scheme.outlineVariant,
            ),
            "icons" to ICONS,
        )
    }

    /** _peekResolveSourceTopBackdropColor：root Container 头部的 color 或渐变首色 */
    fun sourceTopBackdropColor(source: String): Long? {
        val root = Regex("""widget\s+root\s*=\s*Container\s*\(""").find(source) ?: return null
        val rest = source.substring(root.range.last + 1)
        val child = Regex("""\bchild\s*:""").find(rest)
        val end = child?.range?.first ?: minOf(1600, rest.length)
        val header = rest.substring(0, end)
        fun parse(hex: String): Long? {
            val h = hex.removePrefix("0x").removePrefix("0X")
            if (h.length != 6 && h.length != 8) return null
            val v = h.toLongOrNull(16) ?: return null
            val argb = if (h.length == 6) (0xFF000000L or v) else v
            return if ((argb ushr 24) and 0xFF == 0L) null else argb
        }
        Regex("""\bcolor\s*:\s*(0x[0-9a-fA-F]{6,8})""").find(header)?.let { m -> parse(m.groupValues[1])?.let { return it } }
        Regex("""\bcolors\s*:\s*\[\s*(0x[0-9a-fA-F]{6,8})""").find(header)?.let { m -> return parse(m.groupValues[1]) }
        return null
    }
}
