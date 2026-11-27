package com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui

import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import com.github.tvbox.osc.mobile.ui.adaptive.bottomNavClearance
import com.github.tvbox.osc.mobile.ui.adaptive.tabContentPadding
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.DoubanHotApi
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.DoubanHotMapper
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.DoubanHotSectionDef
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendItem
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ext.zhuiju.settings.RecommendStore
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 追剧推荐页：
 * 沉浸式背景 + 豆瓣热播轮播（16:9 + TMDB 字标 + 8s 轮换）+ 七个热播分区（两行网格 + 查看更多）。
 * 简约风格不铺沉浸背景、跟随主题底色。
 */
@Composable
fun RecommendScreen(
    onOpenTmdbDetail: (Int, Boolean) -> Unit,
    onOpenSearch: (String) -> Unit,
    bottomInset: androidx.compose.foundation.layout.PaddingValues = androidx.compose.foundation.layout.PaddingValues(0.dp),
) {
    val scheme = MaterialTheme.colorScheme
    val simple = RecommendStore.portraitStyle == "simple"
    val isDark = scheme.background.luminanceDark()
    val textColor = if (simple && !isDark) Color(0xDD000000) else Color.White
    val subTextColor = if (simple && !isDark) Color(0xFF616161) else Color.White.copy(alpha = 0.7f)

    // 数据放 ViewModel：切 Tab / 进详情回来不重新加载
    val vm: RecommendViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val bannerItems = vm.bannerItems
    val bannerLoading = vm.bannerLoading
    val bannerIndex = vm.bannerIndex
    val hotError = vm.hotError
    val sectionItems = vm.sectionItems
    LaunchedEffect(Unit) { vm.loadAll() }
    // 「查看更多」整页覆盖
    var moreSection by remember { mutableStateOf<DoubanHotSectionDef?>(null) }

    // 查看更多整页
    moreSection?.let { section ->
        androidx.activity.compose.BackHandler { moreSection = null }
        HotSectionPageScreen(
            section = section,
            excludeKeys = bannerKeysOf(bannerItems),
            onBack = { moreSection = null },
            onOpenItem = { item ->
                val tmdbId = item.tmdbId
                if (tmdbId != null && tmdbId > 0) onOpenTmdbDetail(tmdbId, item.isMovie)
            },
        )
        return
    }

    // 系统栏图标跟随背景：沉浸=浅色，简约竖屏=主题基调
    SystemBarIconClaim(lightIcons = if (simple) isDark else true)
    val navigationListState = androidx.compose.foundation.lazy.rememberLazyListState()
    com.github.tvbox.osc.mobile.ui.adaptive.NavigationScrollToTop(navigationListState)

    Box(
        Modifier
            .fillMaxSize()
            .background(if (simple) scheme.background else Color.Black),
    ) {
        // 沉浸式背景：当前轮播 backdrop 双层模糊
        if (!simple && bannerItems.isNotEmpty()) {
            RecommendAmbientBackground(items = bannerItems, currentIndex = bannerIndex)
        }

        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                // 横屏让出左侧导航栏与挖孔，沉浸背景仍铺满
                .tabContentPadding(),
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                state = navigationListState,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    bottom = bottomNavClearance(100.dp + bottomInset.calculateBottomPadding()),
                ),
            ) {
                item(key = "banner") {
                    HeroBanner(
                        items = bannerItems,
                        loading = bannerLoading,
                        index = bannerIndex,
                        onNext = { vm.nextBanner() },
                        onPrev = { vm.prevBanner() },
                        onTap = { item ->
                            val tmdbId = item.tmdbId
                            if (tmdbId != null && tmdbId > 0) onOpenTmdbDetail(tmdbId, item.isMovie)
                            else if (item.title.isNotEmpty()) onOpenSearch(item.title)
                        },
                        textColor = textColor,
                        subTextColor = subTextColor,
                    )
                }
                if (hotError.isNotEmpty()) {
                    item(key = "error") { HotErrorHint(hotError) }
                }
                item { Spacer(Modifier.height(16.dp)) }
                DoubanHotApi.sectionDefs.forEach { def ->
                    val items = sectionItems[def.collection].orEmpty()
                    item(key = "sec_${def.collection}") {
                        Column {
                            HotSectionHeader(
                                title = def.title,
                                subTitle = def.subTitle,
                                accent = def.color,
                                textColor = textColor,
                                subTextColor = subTextColor,
                                onMore = { moreSection = def },
                            )
                            HotSectionGrid(
                                items = items,
                                loading = bannerLoading || (items.isEmpty() && sectionItems.isEmpty()),
                                onTapItem = { item ->
                                    val tmdbId = item.tmdbId
                                    if (tmdbId != null && tmdbId > 0) onOpenTmdbDetail(tmdbId, item.isMovie)
                                    else if (item.title.isNotEmpty()) onOpenSearch(item.title)
                                },
                                textColor = textColor,
                                subTextColor = subTextColor,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 轮播条目的去重键：id 之外再按「标题 + 年份」 */
fun bannerKeysOf(banner: List<RecommendItem>): Set<String> =
    banner.flatMap { listOf(it.id, "${it.title}|${it.year.orEmpty()}") }.toSet()

/** 轮播里出现过的，下面的分区不再重复 */
fun excludeItems(items: List<RecommendItem>, keys: Set<String>): List<RecommendItem> =
    items.filter { !keys.contains(it.id) && !keys.contains("${it.title}|${it.year.orEmpty()}") }

private fun Color.luminanceDark(): Boolean = (red + green + blue) / 3f < 0.5f

/** 沉浸式背景：同图双层（清晰 0.28 + blur 0.74 放大 1.12），随轮播切换 800ms 交叉淡入 */
@Composable
private fun RecommendAmbientBackground(items: List<RecommendItem>, currentIndex: Int) {
    val urls = items.map { it.fullBackdropPath.ifEmpty { it.fullPosterPath } }.filter { it.isNotEmpty() }
    if (urls.isEmpty()) return
    val safeIndex = currentIndex.coerceIn(0, urls.size - 1)
    val url = urls[safeIndex]
    Crossfade(targetState = url, animationSpec = tween(800), label = "recommendAmbient") { image ->
        Box(Modifier.fillMaxSize()) {
            // 底层：清晰原图
            AsyncImage(
                model = rememberPicModel(image),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.28f },
            )
            // 上层：同图模糊放大
            AsyncImage(
                model = rememberPicModel(image),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.12f
                        scaleY = 1.12f
                        alpha = 0.74f
                    }
                    .blur(24.dp),
            )
            // 遮罩：纵向压暗
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.2f),
                        0.56f to Color.Black.copy(alpha = 0.08f),
                        1f to Color.Black.copy(alpha = 0.26f),
                    ),
                ),
            )
        }
    }
}

/** 顶部轮播：16:9 横图铺满 + TMDB 字标 + 右下指示点 + 8s 自动轮换 + 左右滑切换 */
@Composable
private fun HeroBanner(
    items: List<RecommendItem>,
    loading: Boolean,
    index: Int,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onTap: (RecommendItem) -> Unit,
    textColor: Color = Color.White,
    subTextColor: Color = Color.White.copy(alpha = 0.7f),
) {
    // 8s 自动轮换：切页由 VM 读最新 index，无闭包捕获问题
    LaunchedEffect(items.size) {
        while (items.size > 1) {
            delay(8000)
            onNext()
        }
    }
    // 横屏 / 平板：横图按原比例放在右边、左边放文字。以前整屏宽 × 62% 屏高铺满，
    // 16:9 的图被裁成 2.4:1，只剩画面正中一截（脸只剩嘴、手只剩手铐），也没有片名
    val layout = com.github.tvbox.osc.mobile.ui.adaptive.windowLayout()
    if (layout.landscape && layout.widthDp >= 720) {
        WideHeroBanner(items, loading, index, onNext, onPrev, onTap, textColor, subTextColor)
        return
    }
    val bannerHeight = run {
        val config = LocalConfiguration.current
        val screenH = config.screenHeightDp.dp
        // 横屏屏高矮：轮播最多占屏高的 62%，下面的分区才露得出来
        val maxFraction = if (config.screenWidthDp > config.screenHeightDp) 0.62f else 0.42f
        (config.screenWidthDp.dp * 0.5625f).coerceIn(150.dp, screenH * maxFraction)
    }

    if (loading && items.isEmpty()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(bannerHeight)
                .background(Color.White.copy(alpha = 0.06f)),
        )
        return
    }
    if (items.isEmpty()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(bannerHeight),
            contentAlignment = Alignment.Center,
        ) {
            Text("暂无推荐内容", color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
        }
        return
    }
    val safeIndex = index.coerceIn(0, items.size - 1)
    val current = items[safeIndex]

    Box(
        Modifier
            .fillMaxWidth()
            .height(bannerHeight)
            .pointerInput(items.size, onNext, onPrev) {
                // 按整个手势的累计位移判断，抬手才切；切页回调进 VM 读最新 index
                var totalDrag = 0f
                detectHorizontalDragGestures(
                    onDragStart = { totalDrag = 0f },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        totalDrag += dragAmount
                    },
                    onDragEnd = {
                        if (totalDrag < -80) onNext()
                        else if (totalDrag > 80) onPrev()
                    },
                )
            }
            .clickable { onTap(current) },
    ) {
        Crossfade(targetState = safeIndex, animationSpec = tween(500), label = "heroBanner") { i ->
            val item = items.getOrElse(i) { items.first() }
            val image = item.fullBackdropPath.ifEmpty { item.fullPosterPath }
            Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.12f))) {
                if (image.isNotEmpty()) {
                    AsyncImage(
                        model = rememberPicModel(image),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        // 有 logo 才在底部压一点点暗，保证 logo 看得清
        if (current.fullLogoPath.isNotEmpty()) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(84.dp)
                    .background(
                        Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.35f)),
                    ),
            )
            AsyncImage(
                model = rememberPicModel(current.fullLogoPath),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                alignment = Alignment.CenterStart,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, bottom = 16.dp)
                    .fillMaxWidth()
                    .height(56.dp),
            )
        }
        // 指示器（最多 5 个点，当前项拉长）
        if (items.size > 1) {
            Row(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 14.dp),
            ) {
                val dotCount = items.size.coerceAtMost(5)
                repeat(dotCount) { dot ->
                    val active = dot == safeIndex % dotCount.coerceAtLeast(1)
                    Box(
                        Modifier
                            .padding(start = 4.dp)
                            .size(width = if (active) 16.dp else 6.dp, height = 5.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(if (active) Color.White else Color.White.copy(alpha = 0.4f)),
                    )
                }
            }
        }
    }
}

/**
 * 宽屏轮播：横图保持 16:9 原比例贴在右侧，左缘和底边渐隐进页面背景（沉浸模式是模糊海报，简约模式是主题底色）；
 * 左侧是字标（没有就用片名）、评分 / 年份 / 类型、两三行简介和「查看详情」，指示点在文字下面。
 */
@Composable
private fun WideHeroBanner(
    items: List<RecommendItem>,
    loading: Boolean,
    index: Int,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onTap: (RecommendItem) -> Unit,
    textColor: Color,
    subTextColor: Color,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val config = LocalConfiguration.current
        val width = maxWidth
        val height = minOf(config.screenHeightDp.dp * 0.62f, width * 0.68f * 0.5625f).coerceAtLeast(240.dp)
        val imageWidth = (height / 0.5625f).coerceAtMost(width)
        if (items.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
                if (loading) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp, color = subTextColor)
                else Text("暂无推荐内容", color = subTextColor, fontSize = 13.sp)
            }
            return@BoxWithConstraints
        }
        val safeIndex = index.coerceIn(0, items.size - 1)
        val current = items[safeIndex]
        Box(
            Modifier
                .fillMaxWidth()
                .height(height)
                .pointerInput(items.size, onNext, onPrev) {
                    var totalDrag = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { totalDrag = 0f },
                        onHorizontalDrag = { change, dragAmount -> change.consume(); totalDrag += dragAmount },
                        onDragEnd = {
                            if (totalDrag < -80) onNext() else if (totalDrag > 80) onPrev()
                        },
                    )
                }
                .clickable { onTap(current) },
        ) {
            // 横图：右对齐、原比例，左 40% 和底部 28% 渐隐成透明
            Crossfade(
                targetState = safeIndex,
                animationSpec = tween(600),
                label = "wideHero",
                modifier = Modifier.align(Alignment.TopEnd).width(imageWidth).fillMaxHeight(),
            ) { i ->
                val item = items.getOrElse(i) { items.first() }
                val image = item.fullBackdropPath.ifEmpty { item.fullPosterPath }
                if (image.isNotEmpty()) {
                    AsyncImage(
                        model = rememberPicModel(image),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    Brush.horizontalGradient(
                                        0f to Color.Transparent,
                                        0.18f to Color.Black.copy(alpha = 0.35f),
                                        0.42f to Color.Black,
                                        1f to Color.Black,
                                    ),
                                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                                )
                                drawRect(
                                    Brush.verticalGradient(
                                        0f to Color.Black,
                                        0.72f to Color.Black,
                                        1f to Color.Transparent,
                                    ),
                                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                                )
                            },
                    )
                }
            }
            // 左侧文字
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 28.dp, bottom = 26.dp, end = 24.dp)
                    .width((width * 0.40f).coerceIn(280.dp, 460.dp)),
            ) {
                if (current.fullLogoPath.isNotEmpty()) {
                    AsyncImage(
                        model = rememberPicModel(current.fullLogoPath),
                        contentDescription = current.title,
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.BottomStart,
                        modifier = Modifier.fillMaxWidth(0.82f).height(84.dp),
                    )
                } else {
                    Text(
                        current.title,
                        color = textColor,
                        fontSize = 30.sp,
                        lineHeight = 36.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(12.dp))
                // 豆瓣的 genreTitle 往往已经是「2026 / 韩国 / 剧情 / 演员」，年份不再重复拼一遍
                val genre = current.genreTitle?.takeIf { it.isNotBlank() }
                val year = current.year?.takeIf { it.isNotBlank() && (genre == null || !genre.contains(it)) }
                val meta = listOfNotNull(year, genre, current.episodesInfo?.takeIf { it.isNotBlank() })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    current.rating?.takeIf { it > 0 }?.let { r ->
                        Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFC107), modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(3.dp))
                        Text(String.format(java.util.Locale.US, "%.1f", r), color = textColor, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        if (meta.isNotEmpty()) Text("  ·  ", color = subTextColor, fontSize = 13.sp)
                    }
                    Text(meta.joinToString(" · "), color = subTextColor, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // 副标题经常就是上面那行类型信息，重复的不显示
                val desc = current.description?.takeIf { it.isNotBlank() }
                    ?: current.subTitle?.takeIf { sub -> sub.isNotBlank() && meta.none { m -> m.contains(sub) || sub.contains(m) } }
                if (desc != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(desc, color = subTextColor, fontSize = 13.sp, lineHeight = 20.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(textColor.copy(alpha = 0.92f))
                            .clickable { onTap(current) }
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Info, null, tint = if (textColor.red > 0.5f) Color.Black else Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("查看详情", color = if (textColor.red > 0.5f) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (items.size > 1) {
                        Spacer(Modifier.width(20.dp))
                        val dotCount = items.size.coerceAtMost(8)
                        repeat(dotCount) { dot ->
                            val active = dot == safeIndex % dotCount
                            Box(
                                Modifier
                                    .padding(end = 5.dp)
                                    .size(width = if (active) 18.dp else 6.dp, height = 5.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(if (active) textColor else textColor.copy(alpha = 0.35f)),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 豆瓣服务没配好或服务端过旧时的提示 */
@Composable
private fun HotErrorHint(message: String) {
    Box(Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFFFF9800).copy(alpha = 0.12f))
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Info, null, tint = Color(0xFFFF9800), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(message, fontSize = 13.sp, color = Color(0xFFFF9800))
        }
    }
}

/** 分区头：竖条 + 标题 + 副标题 + 更多 chip */
@Composable
private fun HotSectionHeader(
    title: String,
    subTitle: String,
    accent: Long,
    textColor: Color,
    subTextColor: Color,
    onMore: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onMore)
            .padding(start = 16.dp, top = 22.dp, end = 10.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(4.dp)
                .height(18.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color(accent)),
        )
        Spacer(Modifier.width(10.dp))
        Text(title, color = textColor, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (subTitle.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text(
                subTitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = subTextColor,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f, fill = false),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        Spacer(Modifier.width(10.dp))
        // 更多 chip 紧跟在描述后面
        Row(
            Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(textColor.copy(alpha = 0.1f))
                .padding(start = 10.dp, top = 5.dp, end = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("更多", color = textColor, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Icon(Icons.Rounded.ChevronRight, null, tint = textColor, modifier = Modifier.size(16.dp))
        }
    }
}

/** 评分标签：磨砂深色底 + 金色星 */
@Composable
private fun HotRatingBadge(rating: Double, large: Boolean = false) {
    Row(
        Modifier
            .clip(RoundedCornerShape(if (large) 9.dp else 5.dp))
            .background(Color.Black.copy(alpha = 0.5f))
            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(if (large) 9.dp else 5.dp))
            .padding(horizontal = if (large) 9.dp else 5.dp, vertical = if (large) 4.dp else 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFC53D), modifier = Modifier.size(if (large) 15.dp else 11.dp))
        Spacer(Modifier.width(if (large) 4.dp else 2.dp))
        Text(
            String.format(java.util.Locale.US, "%.1f", rating),
            color = Color.White,
            fontSize = if (large) 14.sp else 11.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = if (large) 15.sp else 12.sp,
        )
    }
}

/** 角标：集数、更新状态 */
@Composable
private fun HotCardBadge(text: String, color: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(color)
            .padding(horizontal = 5.dp, vertical = 2.dp),
    ) {
        Text(text, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** 豆瓣卡片副标题解析：年份 / 国家 / 类型 / 导演 / 演员 */
private data class CardSubtitleParts(
    val country: String,
    val genres: List<String>,
    val directors: String,
    val actors: String,
)

private fun parseCardSubtitle(subtitle: String?): CardSubtitleParts {
    val parts = subtitle.orEmpty().split("/").map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.size < 3) return CardSubtitleParts("", emptyList(), "", "")
    return CardSubtitleParts(
        country = parts[1],
        genres = parts[2].split(Regex("""\s+""")).filter { it.isNotEmpty() },
        directors = if (parts.size > 3) parts[3] else "",
        actors = if (parts.size > 4) parts.subList(4, parts.size).joinToString(" ") else "",
    )
}

/** 分区卡片：16:9 横图 + 角标 + 标题 + 信息 + 标签 */
@Composable
private fun HotItemCard(
    item: RecommendItem,
    compact: Boolean,
    textColor: Color,
    subTextColor: Color,
    onTap: () -> Unit,
) {
    val card = parseCardSubtitle(item.subTitle)
    val image = item.fullBackdropPath.ifEmpty { item.fullPosterPath }
    val info = listOfNotNull(
        card.country.takeIf { it.isNotEmpty() },
        card.actors.takeIf { it.isNotEmpty() },
        card.directors.takeIf { card.actors.isEmpty() && it.isNotEmpty() },
    ).joinToString(" · ")
    val chips = listOfNotNull(item.year?.takeIf { it.isNotEmpty() }) + card.genres.take(3)
    val episodes = item.episodesInfo.orEmpty()

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onTap),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.12f)),
        ) {
            if (image.isNotEmpty()) {
                AsyncImage(
                    model = rememberPicModel(image),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if ((item.rating ?: 0.0) > 0) {
                Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                    HotRatingBadge(item.rating ?: 0.0)
                }
            }
            if (episodes.isNotEmpty()) {
                Box(Modifier.align(Alignment.BottomEnd).padding(6.dp)) {
                    HotCardBadge(episodes, Color.Black.copy(alpha = 0.6f))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            item.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = textColor,
            fontSize = if (compact) 14.sp else 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (info.isNotEmpty()) {
            Spacer(Modifier.height(3.dp))
            Text(info, maxLines = 1, overflow = TextOverflow.Ellipsis, color = subTextColor, fontSize = if (compact) 11.5.sp else 12.5.sp)
        }
        if (chips.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            // 标签行只放得下的那几个：放不下的整个不显示，不会被切掉半个字；高度随字号走
            FitRow(spacing = 6.dp, modifier = Modifier.fillMaxWidth()) {
                chips.forEachIndexed { index, chip ->
                    Box(
                        Modifier
                            .heightIn(min = 20.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (index == 0) Color(0xFF1F7A4D).copy(alpha = 0.85f) else textColor.copy(alpha = 0.08f))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(chip, color = if (index == 0) Color.White else subTextColor, fontSize = 11.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

/** 单行排列：从左往右放，下一个放不下就停，剩下的不显示（不换行、不裁半个） */
@Composable
private fun FitRow(
    spacing: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    androidx.compose.ui.layout.Layout(content = content, modifier = modifier) { measurables, constraints ->
        val gap = spacing.roundToPx()
        // 按标签的完整宽度测量，避免超长标签先被压窄后误判为放得下。
        val loose = constraints.copy(minWidth = 0, maxWidth = androidx.compose.ui.unit.Constraints.Infinity, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val shown = ArrayList<androidx.compose.ui.layout.Placeable>()
        var used = 0
        for (p in placeables) {
            val need = if (shown.isEmpty()) p.width else used + gap + p.width
            if (need > constraints.maxWidth) break
            shown += p
            used = need
        }
        val height = shown.maxOfOrNull { it.height } ?: 0
        layout(constraints.maxWidth, height) {
            var x = 0
            for (p in shown) {
                p.placeRelative(x, (height - p.height) / 2)
                x += p.width + gap
            }
        }
    }
}

/** 竖版海报卡：2:3 海报 + 角标 + 标题 + 一行信息（查看更多页竖屏用） */
@Composable
private fun HotPosterCard(
    item: RecommendItem,
    textColor: Color,
    subTextColor: Color,
    onTap: () -> Unit,
) {
    val card = parseCardSubtitle(item.subTitle)
    val image = item.fullPosterPath.ifEmpty { item.fullBackdropPath }
    val info = listOfNotNull(
        item.year?.takeIf { it.isNotEmpty() },
        card.genres.take(2).joinToString(" ").takeIf { it.isNotEmpty() },
    ).joinToString(" · ")
    val episodes = item.episodesInfo.orEmpty()

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onTap),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.12f)),
        ) {
            if (image.isNotEmpty()) {
                AsyncImage(
                    model = rememberPicModel(image),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if ((item.rating ?: 0.0) > 0) {
                Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                    HotRatingBadge(item.rating ?: 0.0)
                }
            }
            if (episodes.isNotEmpty()) {
                Box(Modifier.align(Alignment.BottomEnd).padding(6.dp)) {
                    HotCardBadge(episodes, Color.Black.copy(alpha = 0.6f))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = textColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        if (info.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            Text(info, maxLines = 1, overflow = TextOverflow.Ellipsis, color = subTextColor, fontSize = 11.sp)
        }
    }
}

/** 分区内容：窄屏两列，最多六个，其余进「查看更多」 */
@Composable
private fun HotSectionGrid(
    items: List<RecommendItem>,
    loading: Boolean,
    onTapItem: (RecommendItem) -> Unit,
    textColor: Color,
    subTextColor: Color,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.padding(horizontal = 16.dp)) {
        // 窄屏两列、中屏三列，横屏/平板按宽度加列（每列不小于 200dp），始终摆两行
        val columns = when {
            maxWidth < 520.dp -> 2
            maxWidth < 800.dp -> 3
            else -> com.github.tvbox.osc.mobile.ui.adaptive.adaptiveColumns(maxWidth, 200.dp, 12.dp, min = 4, max = 6)
        }
        val visible = items.take(columns * if (columns <= 3) 3 else 2)
        val showSkeleton = loading && visible.isEmpty()
        if (!showSkeleton && visible.isEmpty()) return@BoxWithConstraints
        val spacing = 12.dp
        val cardWidth = (maxWidth - spacing * (columns - 1)) / columns
        val skeletonCount = if (columns <= 3) 6 else columns * 2
        val count = if (showSkeleton) skeletonCount else visible.size
        // 不按「图高 + 78dp」估算整块高度：系统字体或显示大小调大后，文字区会比估算的高，
        // 固定高度的网格把超出部分全压到最后一行，横屏平板上第二行的信息和标签就被裁掉了。
        // 每个分区最多 12 张卡，直接逐行排，高度由内容撑开。
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            for (start in 0 until count step columns) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing)) {
                    for (index in start until start + columns) {
                        Box(Modifier.weight(1f)) {
                            when {
                                index >= count -> Unit
                                showSkeleton -> SectionSkeletonCard(cardWidth)
                                else -> {
                                    val item = visible[index]
                                    HotItemCard(item, compact = true, textColor = textColor, subTextColor = subTextColor, onTap = { onTapItem(item) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionSkeletonCard(width: androidx.compose.ui.unit.Dp) {
    Column {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.1f)),
        )
        Spacer(Modifier.height(8.dp))
        Box(Modifier.width(width * 0.7f).height(12.dp).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.1f)))
        Spacer(Modifier.height(8.dp))
        Box(Modifier.width(width * 0.5f).height(10.dp).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.1f)))
    }
}

/** 分区「查看更多」整页：竖屏三列竖版海报卡，滚动到底自动加载 */
@Composable
private fun HotSectionPageScreen(
    section: DoubanHotSectionDef,
    excludeKeys: Set<String>,
    onBack: () -> Unit,
    onOpenItem: (RecommendItem) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.background.luminanceDark()
    val background = if (isDark) Color(0xFF121212) else Color(0xFFF5F5F5)
    val textColor = if (isDark) Color.White else Color(0xDD000000)
    val subTextColor = if (isDark) Color(0xFFB3B3B3) else Color(0xFF757575)

    val pageSize = 12
    val items = remember { androidx.compose.runtime.mutableStateListOf<RecommendItem>() }
    var revision by remember { mutableIntStateOf(0) }
    var fetched by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var loadedOnce by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun loadMore() {
        android.util.Log.i("DoubanHot", "more loadMore start loading=$loading hasMore=$hasMore")
        if (loading || !hasMore) return
        loading = true
        scope.launch {
            val page = DoubanHotApi.fetch(section.collection, start = fetched, count = pageSize)
            android.util.Log.i("DoubanHot", "more fetch done items=${page?.items?.size ?: -1}")
            loading = false
            loadedOnce = true
            if (page == null) {
                if (items.isEmpty()) error = "加载失败，检查一下豆瓣服务"
                hasMore = false
                revision++
                return@launch
            }
            error = ""
            fetched += page.items.size
            val mapped = excludeItems(DoubanHotMapper.mapAll(page.items), excludeKeys)
            items.addAll(mapped)
            android.util.Log.i("DoubanHot", "more mapped total=${items.size}")
            // 上游没给新条目就别再翻了
            hasMore = page.hasMore && page.items.isNotEmpty()
            revision++
        }
    }

    LaunchedEffect(Unit) { loadMore() }
    // 一屏没铺满就没有可滚动区域，补拉直到能滚
    LaunchedEffect(revision) {
        if (hasMore && !loading && items.size < 18) loadMore()
    }

    Box(Modifier.fillMaxSize().background(background)) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .tabContentPadding(),
        ) {
            // AppBar：竖条 + 标题
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(start = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = textColor)
                }
                Box(
                    Modifier
                        .width(4.dp)
                        .height(18.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(section.color)),
                )
                Spacer(Modifier.width(10.dp))
                Text(section.title, color = textColor, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }

            val moreColumns = with(com.github.tvbox.osc.mobile.ui.adaptive.windowLayout()) {
                // 竖屏手机保持三列，横屏/平板按宽度加列（海报卡约 130dp）
                if (widthDp < 520) 3 else (widthDp / 130).coerceIn(4, 9)
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(moreColumns),
                state = rememberLazyGridState(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 18.dp, top = 16.dp, end = 18.dp, bottom = 32.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(items) { item ->
                    HotPosterCard(item, textColor = textColor, subTextColor = subTextColor, onTap = { onOpenItem(item) })
                }
                item(key = "footer", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (error.isNotEmpty()) {
                            Text(error, color = subTextColor, fontSize = 13.sp)
                            Spacer(Modifier.height(12.dp))
                            TextButton(onClick = { hasMore = true; loadMore() }) { Text("重试") }
                        } else if (loading || !loadedOnce) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        } else if (!hasMore) {
                            Text("没有更多了", color = subTextColor, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}
