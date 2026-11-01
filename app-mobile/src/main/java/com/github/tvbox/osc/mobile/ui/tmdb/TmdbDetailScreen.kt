package com.github.tvbox.osc.mobile.ui.tmdb

import android.widget.Toast
import com.github.tvbox.osc.mobile.ui.doubanreview.DoubanReviewTab
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbCastMember
import com.github.tvbox.osc.mobile.tmdb.TmdbCrewMember
import com.github.tvbox.osc.mobile.tmdb.TmdbEpisodeDetail
import com.github.tvbox.osc.mobile.tmdb.TmdbItem
import com.github.tvbox.osc.mobile.tmdb.TmdbSeasonSummary
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim

/**
 * TMDB 详情页（手机布局）：样式一（沉浸海报）/ 样式二（居中沉浸），
 * 一比一复刻 PeekPro TmdbDetailView 的 _buildMobileLayout / _buildMobileLayoutStyle2。
 * 状态栏白字，背景为海报底色接缝 + 压暗渐变。
 */
@Composable
fun TmdbDetailScreen(
    tmdbId: Int,
    isMovie: Boolean,
    vodRef: TmdbVodRef?,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onOpenPerson: (Int) -> Unit,
    onOpenSeason: (Int, Int) -> Unit,
    onOpenItem: (Int, Boolean) -> Unit,
    onOpenEditMatch: () -> Unit,
    onSkipTmdb: (() -> Unit)? = null,
    inlineCanShowEpisodes: Boolean = false,
    onInlineEpisodeClick: () -> Unit = {},
    hazeState: dev.chrisbanes.haze.HazeState? = null,
) {
    val vm: TmdbDetailViewModel = viewModel(key = "tmdb_$tmdbId")
    // 沉浸海报整页深色底（样式一/二同语言），系统栏图标固定浅色（PeekPro 状态栏白字）
    SystemBarIconClaim(lightIcons = true)
    LaunchedEffect(tmdbId, isMovie, vodRef) { vm.start(tmdbId, isMovie, vodRef) }

    val state by vm.state.collectAsStateWithLifecycle()
    val tints by vm.tints.collectAsStateWithLifecycle()
    val bottomColors by vm.bottomColors.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val screenW = LocalConfiguration.current.screenWidthDp.dp
    val screenH = LocalConfiguration.current.screenHeightDp.dp
    val style2 = TmdbStore.style2Enabled

    // 追更/剧评玻璃面板（PeekPro _showZhuijuPanel 的 showModalBottomSheet）
    var zhuijuPanelOpen by remember { mutableStateOf(false) }
    var doubanPanelOpen by remember { mutableStateOf(false) }
    var panelReview by remember { mutableStateOf<com.github.tvbox.osc.mobile.data.doubanreview.DoubanReviewItem?>(null) }

    val posterUrl = TmdbApi.getImageUrl(state.posterPath, "w780")
    val bgUrl = TmdbApi.getImageUrl(state.backdropPath ?: state.posterPath, "w1280")
    // 接缝色：海报底部取色，未就绪时用色板兜底
    val isPortraitScreen = screenH >= screenW
    // 横屏（平板/折叠屏横放、手机横放）英雄图换横版剧照，竖版海报横着铺会只剩一截脸
    val heroUrl = if (isPortraitScreen) posterUrl.ifEmpty { bgUrl } else bgUrl.ifEmpty { posterUrl }
    val heroAspect = if (isPortraitScreen || bgUrl.isEmpty()) 1.5f else 9f / 16f
    val backgroundImage = heroUrl.ifEmpty { bgUrl }
    val expandedHeight = when {
        // 横屏：英雄图占屏高的 78%，标题和播放按钮在首屏内
        !isPortraitScreen -> screenH * 0.78f
        style2 -> minOf(screenH * 0.58f, 640.dp)
        else -> minOf(maxOf(screenH * 0.72f, screenW / (2f / 3f)), screenH * 0.88f)
    }
    LaunchedEffect(backgroundImage, expandedHeight) {
        if (backgroundImage.isNotEmpty()) {
            vm.artworkTint(backgroundImage, context)
            vm.artworkBottomColor(
                backgroundImage,
                heroVisibleFraction(screenW, expandedHeight, heroAspect),
                context,
            )
        }
    }
    val fallback = tints[backgroundImage]?.firstOrNull()
    val seamColor = bottomColors["$backgroundImage|${seamBucket(screenW, expandedHeight, heroAspect)}"]
        ?: fallbackSeam(fallback)

    if (state.loading) {
        TmdbDetailSkeleton(style2 = style2, screenWidth = screenW, screenHeight = screenH)
        return
    }
    if (state.error.isNotEmpty()) {
        TmdbErrorView(
            error = state.error,
            onRetry = vm::load,
            onBack = onBack,
            onSkip = onSkipTmdb.takeIf { vodRef != null },
        )
        return
    }

    val scroll = rememberScrollState()
    val threshold = with(androidx.compose.ui.platform.LocalDensity.current) {
        (expandedHeight - 56.dp - 0.dp).toPx()
    }
    val isPinned = scroll.value >= threshold

    Box(Modifier.fillMaxSize().background(seamColor)) {
        // 横屏：横版剧照铺满的影片页（TmdbLandscapeLayout），竖屏保持样式一/二原样
        if (!isPortraitScreen) {
            TmdbLandscapeLayout(
                state = state,
                vm = vm,
                isMovie = isMovie,
                hasVod = vodRef != null,
                canShowEpisodes = inlineCanShowEpisodes,
                screenHeight = screenH,
                onBack = onBack,
                onPlay = onPlay,
                onEditMatch = onOpenEditMatch,
                onEpisodes = onInlineEpisodeClick,
                onZhuiju = { zhuijuPanelOpen = true },
                onDouban = { doubanPanelOpen = true },
                onRefreshArtwork = {
                    val msg = vm.refreshArtwork(false, false)
                    Toast.makeText(context, msg ?: "当前没有更多可切换图片", Toast.LENGTH_SHORT).show()
                },
                onOpenPerson = onOpenPerson,
                onOpenSeason = onOpenSeason,
                onOpenItem = onOpenItem,
            )
        } else {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll),
        ) {
            // ---------- 英雄图 ----------
            Box(Modifier.fillMaxWidth().height(expandedHeight)) {
                if (heroUrl.isNotEmpty()) {
                    Crossfade(targetState = heroUrl, animationSpec = tween(420), label = "hero") { url ->
                        AsyncImage(
                            model = rememberPicModel(url),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.TopCenter,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                // 渐隐蒙版：末端就是页面底色
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Black.copy(alpha = 0.15f),
                                0.5f to seamColor.copy(alpha = 0f),
                                0.68f to seamColor.copy(alpha = 0.25f),
                                0.85f to seamColor.copy(alpha = 0.7f),
                                0.94f to seamColor.copy(alpha = 0.95f),
                                1.0f to seamColor,
                            ),
                        ),
                    ),
                )
                // 底部标题区
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = if (style2) 4.dp else 16.dp)
                        .graphicsLayer { alpha = if (isPinned) 0f else 1f },
                    horizontalAlignment = if (style2) Alignment.CenterHorizontally else Alignment.Start,
                ) {
                    if (style2) {
                        TitleVisual(
                            title = state.title,
                            logoUrl = TmdbApi.getImageUrl(state.logoPath, "original"),
                            fontSize = if (state.logoPath != null) 22 else 30,
                            logoHeight = if (state.logoPath != null) 96 else 64,
                            center = true,
                        )
                        Spacer(Modifier.height(6.dp))
                        MetaRow(state = state, center = true)
                    } else {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Box(Modifier.weight(1f)) {
                                TitleVisual(
                                    title = state.title,
                                    logoUrl = TmdbApi.getImageUrl(state.logoPath, "original"),
                                    fontSize = 28,
                                    logoHeight = 64,
                                    center = false,
                                )
                            }
                            state.vote?.takeIf { it > 0 }?.let {
                                Spacer(Modifier.width(12.dp))
                                InlineRating(it)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        MetaRow(state = state, center = false)
                    }
                }
            }

            // ---------- 内容 ----------
            Column(Modifier.padding(horizontal = 20.dp)) {
                if (style2) {
                    Spacer(Modifier.height(14.dp))
                    state.tagline?.takeIf { it.isNotEmpty() }?.let {
                        Text(
                            it,
                            fontSize = 13.5.sp,
                            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 20.sp,
                            color = Color.White.copy(alpha = 0.74f),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(14.dp))
                    }
                    Style2ActionBar(
                        state = state,
                        vm = vm,
                        hasVod = vodRef != null,
                        canShowEpisodes = inlineCanShowEpisodes,
                        onPlay = onPlay,
                        onEditMatch = onOpenEditMatch,
                        onEpisodes = onInlineEpisodeClick,
                        onZhuiju = { zhuijuPanelOpen = true },
                        onDouban = { doubanPanelOpen = true },
                        onRefreshArtwork = {
                            val msg = vm.refreshArtwork(isPortraitScreen, true)
                            Toast.makeText(context, msg ?: "当前没有更多可切换图片", Toast.LENGTH_SHORT).show()
                        },
                    )
                    Spacer(Modifier.height(24.dp))
                    state.overview?.takeIf { it.trim().isNotEmpty() }?.let {
                        Text(
                            it.trim(),
                            fontSize = 14.5.sp,
                            lineHeight = 24.sp,
                            color = Color.White.copy(alpha = 0.88f),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!isMovie) {
                        Spacer(Modifier.height(16.dp))
                        Style2EpisodesSection(
                            state = state,
                            vm = vm,
                        )
                    }
                    Spacer(Modifier.height(34.dp))
                    ContentSections(
                        state = state,
                        vm = vm,
                        isMovie = isMovie,
                        hasVod = vodRef != null,
                        onOpenPerson = onOpenPerson,
                        onOpenSeason = onOpenSeason,
                        onOpenItem = onOpenItem,
                    )
                    Spacer(Modifier.height(40.dp))
                } else {
                    Spacer(Modifier.height(16.dp))
                    // 播放按钮行：内联模式右侧带「选集」「追更」「剧评」玻璃按钮（PeekPro _buildInlineEpisodeButton/_buildInlineZhuijuButton）
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            FrostedPlayButton(
                                text = "播放",
                                onClick = onPlay,
                            )
                        }
                        if (inlineCanShowEpisodes) {
                            Spacer(Modifier.width(8.dp))
                            // PeekPro FittedBox(scaleDown) 等效：放不下时整组等比缩小，不溢出不挤播放键
                            BoxWithConstraints {
                                var fitScale by androidx.compose.runtime.mutableFloatStateOf(1f)
                                Row(
                    Modifier
                        .graphicsLayer {
                            scaleX = fitScale
                            scaleY = fitScale
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0.5f)
                        }
                        .onSizeChanged { fitScale = minOf(1f, constraints.maxWidth.toFloat() / it.width.coerceAtLeast(1)) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                                    InlineEpisodeButton(onClick = onInlineEpisodeClick)
                                    Spacer(Modifier.width(8.dp))
                                    InlineGlassButton(Icons.Rounded.EventAvailable, "追更") { zhuijuPanelOpen = true }
                                    Spacer(Modifier.width(8.dp))
                                    InlineGlassButton(Icons.Rounded.RateReview, "剧评") { doubanPanelOpen = true }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    state.tagline?.takeIf { it.isNotEmpty() }?.let {
                        Text(
                            it,
                            fontSize = 15.sp,
                            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                            fontWeight = FontWeight.Light,
                            lineHeight = 22.sp,
                            color = Color.White,
                        )
                        Spacer(Modifier.height(16.dp))
                    }
                    state.overview?.takeIf { it.isNotEmpty() }?.let {
                        Text(
                            it,
                            fontSize = 14.sp,
                            lineHeight = 22.sp,
                            color = Color.White.copy(alpha = 0.85f),
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                    ContentSections(
                        state = state,
                        vm = vm,
                        isMovie = isMovie,
                        hasVod = vodRef != null,
                        onOpenPerson = onOpenPerson,
                        onOpenSeason = onOpenSeason,
                        onOpenItem = onOpenItem,
                    )
                    Spacer(Modifier.height(40.dp))
                }
            }
        }

        // 页面压暗（只压下段）
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0f to Color.Transparent,
                        0.85f to Color.Transparent,
                        0.94f to Color.Black.copy(alpha = 0.3f),
                        1f to Color.Black.copy(alpha = 0.55f),
                    ),
                ),
            ),
        )

        // 顶栏（仅样式一）：毛玻璃图标 + 收起后的模糊标题栏；
        // PeekPro 样式二没有顶栏按钮（操作在播放胶囊旁的图标胶囊里），返回靠系统手势
        if (!style2) {
            TopBar(
                isPinned = isPinned,
                hasVod = vodRef != null,
                hasRefreshable = vm.hasRefreshableArtwork,
                onBack = onBack,
                onEditMatch = onOpenEditMatch,
                onRefresh = {
                    val msg = vm.refreshArtwork(isPortraitScreen, isPortraitScreen)
                    Toast.makeText(context, msg ?: "当前没有更多可切换图片", Toast.LENGTH_SHORT).show()
                },
            )
        }
        } // 竖屏版式

        // 追更面板（PeekPro TmdbZhuijuPanel：无遮罩悬浮磨砂玻璃，竖屏 50% 高）
        if (zhuijuPanelOpen) {
            TmdbGlassPanelSheet(
                onDismiss = { zhuijuPanelOpen = false },
            ) {
                TmdbZhuijuPanelContent(
                    title = state.title,
                    vodId = vodRef?.vodId.orEmpty(),
                    tmdbId = tmdbId.toString(),
                    sourceKey = vodRef?.sourceKey,
                    year = state.date?.take(4).orEmpty(),
                    isMovie = isMovie,
                    onDismiss = { zhuijuPanelOpen = false },
                )
            }
        }

        // 剧评面板：同壳，内容复用详情页剧评 tab（深色透明配色配白玻璃）
        if (doubanPanelOpen) {
            TmdbGlassPanelSheet(
                onDismiss = { doubanPanelOpen = false },
            ) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, top = 10.dp, end = 8.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("剧评", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xEBFFFFFF))
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { doubanPanelOpen = false }) {
                            Icon(Icons.Rounded.Close, "关闭", tint = Color(0x8AFFFFFF), modifier = Modifier.size(20.dp))
                        }
                    }
                    androidx.compose.material3.MaterialTheme(
                        colorScheme = androidx.compose.material3.darkColorScheme(
                            background = Color.Transparent,
                            surface = Color.Transparent,
                            surfaceContainer = Color.Black.copy(alpha = 0.18f),
                            surfaceContainerHighest = Color.Black.copy(alpha = 0.24f),
                            surfaceContainerLow = Color.Black.copy(alpha = 0.12f),
                            onSurface = Color.White,
                            onSurfaceVariant = Color.White.copy(alpha = 0.66f),
                            outlineVariant = Color.White.copy(alpha = 0.18f),
                            primary = com.github.tvbox.osc.mobile.ui.theme.LocalAccentTones.current.dark,
                        ),
                    ) {
                        DoubanReviewTab(
                            title = state.title,
                            vodId = vodRef?.vodId ?: "tmdb_$tmdbId",
                            year = state.date?.take(4).orEmpty(),
                            sourceKey = vodRef?.sourceKey,
                            isMovieHint = isMovie,
                            showKey = "tmdb_panel_$tmdbId",
                            onOpenReview = { panelReview = it },
                        )
                    }
                }
            }
        }

        // 面板里点开的单篇剧评：整页覆盖
        panelReview?.let { review ->
            androidx.activity.compose.BackHandler { panelReview = null }
            Box(Modifier.fillMaxSize().zIndex(3f)) {
                com.github.tvbox.osc.mobile.ui.doubanreview.DoubanReviewDetailScreen(
                    reviewId = review.id,
                    preview = review,
                    onBack = { panelReview = null },
                )
            }
        }
    }
}

private fun seamBucket(screenW: androidx.compose.ui.unit.Dp, expandedHeight: androidx.compose.ui.unit.Dp, aspect: Float): Float =
    heroVisibleFraction(screenW, expandedHeight, aspect).let { (it.coerceIn(0.15f, 1f) * 20).toInt() / 20f }

/** cover 裁切后，主图底部落在海报的哪一行 */
private fun heroVisibleFraction(
    heroWidth: androidx.compose.ui.unit.Dp,
    heroHeight: androidx.compose.ui.unit.Dp,
    /** 图片高宽比：竖版海报 1.5，横版剧照 9/16 */
    posterAspect: Float = 1.5f,
): Float {
    val displayHeight = heroWidth * posterAspect
    if (displayHeight <= heroHeight) return 0.98f
    return (heroHeight / displayHeight).coerceIn(0.15f, 0.98f)
}

private fun fallbackSeam(tint: Color?): Color {
    val base = tint ?: Color(0xFF6E2A22)
    return toneArtworkColor(base, 0.22f)
}

/** 按 HSL 把颜色压到目标明度、饱和度至少 0.45 */
private fun toneArtworkColor(color: Color, lightness: Float): Color {
    val hsl = rgbToHsl(color.red, color.green, color.blue)
    val saturation = if (hsl[1] < 0.45f) 0.45f else hsl[1]
    return hslToRgb(hsl[0], saturation.coerceIn(0f, 0.9f), lightness)
}

private fun rgbToHsl(r: Float, g: Float, b: Float): FloatArray {
    val max = maxOf(r, g, b); val min = minOf(r, g, b)
    val hsl = FloatArray(3)
    hsl[2] = (max + min) / 2
    if (max == min) {
        hsl[0] = 0f; hsl[1] = 0f
    } else {
        val d = max - min
        hsl[1] = if (hsl[2] > 0.5f) d / (2f - max - min) else d / (max + min)
        hsl[0] = when (max) {
            r -> (g - b) / d + (if (g < b) 6f else 0f)
            g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        }
        hsl[0] /= 6f
    }
    return hsl
}

private fun hslToRgb(h: Float, s: Float, l: Float): Color {
    fun hue2rgb(p: Float, q: Float, t: Float): Float {
        var t2 = t
        if (t2 < 0f) t2 += 1f
        if (t2 > 1f) t2 -= 1f
        return when {
            t2 < 1f / 6f -> p + (q - p) * 6f * t2
            t2 < 1f / 2f -> q
            t2 < 2f / 3f -> p + (q - p) * (2f / 3f - t2) * 6f
            else -> p
        }
    }
    return if (s == 0f) Color(l, l, l)
    else {
        val q = if (l < 0.5f) l * (1 + s) else l + s - l * s
        val p = 2 * l - q
        Color(hue2rgb(p, q, h + 1f / 3f), hue2rgb(p, q, h), hue2rgb(p, q, h - 1f / 3f))
    }
}

// ---------- 顶栏 ----------

@Composable
private fun TopBar(
    isPinned: Boolean,
    hasVod: Boolean,
    hasRefreshable: Boolean,
    onBack: () -> Unit,
    onEditMatch: () -> Unit,
    onRefresh: () -> Unit,
) {
    Box(Modifier.fillMaxWidth().statusBarsPadding().horizontalSafePadding()) {
        // 收起后的模糊标题栏
        AnimatedVisibility(visible = isPinned, enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .blur(18.dp)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.24f),
                            0.68f to Color.Black.copy(alpha = 0.12f),
                            1f to Color.Transparent,
                        ),
                    ),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(start = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassIconButton(icon = Icons.AutoMirrored.Rounded.ArrowBackIos, contentDescription = "返回", onClick = onBack)
            Spacer(Modifier.weight(1f))
            if (hasVod) {
                GlassIconButton(icon = Icons.Rounded.Edit, contentDescription = "编辑匹配", onClick = onEditMatch)
            }
            if (hasRefreshable) {
                GlassIconButton(icon = Icons.Rounded.Refresh, contentDescription = "切换海报", onClick = onRefresh)
            }
            Spacer(Modifier.width(4.dp))
        }
    }
}

@Composable
fun GlassIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .padding(4.dp)
            .size(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Color.Black.copy(alpha = 0.32f))
            .border(0.5.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

// ---------- 标题（文字或 TMDB logo 图） ----------

@Composable
private fun TitleVisual(
    title: String,
    logoUrl: String,
    fontSize: Int,
    logoHeight: Int,
    center: Boolean,
) {
    if (logoUrl.isNotEmpty()) {
        AsyncImage(
            model = rememberPicModel(logoUrl),
            contentDescription = title,
            contentScale = ContentScale.Fit,
            alignment = if (center) Alignment.Center else Alignment.CenterStart,
            modifier = Modifier
                .fillMaxWidth()
                .height(logoHeight.dp)
                .padding(vertical = 4.dp),
        )
    } else {
        Text(
            text = title,
            fontSize = fontSize.sp,
            fontWeight = FontWeight.ExtraBold,
            lineHeight = (fontSize * 1.15f).sp,
            letterSpacing = (-0.5).sp,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (center) TextAlign.Center else TextAlign.Start,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 标题旁的毛玻璃评分胶囊 */
@Composable
private fun InlineRating(score: Double) {
    Surface(
        color = Color.White.copy(alpha = 0.18f),
        shape = RoundedCornerShape(10.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Star, contentDescription = null, tint = Color(0xFFFFC107), modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                "%.1f".format(score),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
        }
    }
}

// ---------- 元数据行 + 评分徽标 ----------

@Composable
private fun MetaRow(state: TmdbDetailUiState, center: Boolean) {
    val genres = state.movie?.genres ?: state.tv?.genres.orEmpty()
    val items = buildList {
        state.date?.let { add(it) }
        if (genres.isNotEmpty()) add(genres.take(2).joinToString(", ") { it.name })
        state.runtimeText?.let { add(it) }
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (center) Arrangement.Center else Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            items.joinToString("  ·  "),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White.copy(alpha = 0.75f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // PeekPro 用 Flexible 包 meta 文本：占满剩余空间才省略，评分徽标不被挤出屏
            modifier = Modifier.weight(1f, fill = false),
        )
        state.vote?.takeIf { it > 0 }?.let {
            Spacer(Modifier.width(12.dp))
            ScoreBadge("%.1f".format(it))
        }
    }
}

/** 评分标识：官方 TMDB 渐变字标（assets/tmdb.svg 原文件，Coil SvgDecoder 渲染）+ 分数 */
@Composable
private fun ScoreBadge(score: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        coil3.compose.AsyncImage(
            model = "file:///android_asset/tmdb.svg",
            contentDescription = "TMDB",
            modifier = Modifier.height(16.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(score, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.85f))
    }
}

// ---------- 播放按钮 ----------

@Composable
private fun FrostedPlayButton(text: String, onClick: () -> Unit) {
    Surface(
        color = Color.White.copy(alpha = 0.2f),
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.3f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
            Text(
                text,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                letterSpacing = 0.5.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}

// ---------- 样式二操作行 ----------

/** 内联播放的「选集」玻璃按钮：圆角16、白8%底、白12%描边、view_list 图标（对齐播放键等高） */
@Composable
private fun InlineEpisodeButton(onClick: () -> Unit) {
    InlineGlassButton(Icons.Rounded.ViewList, "选集", onClick)
}

/** 追更/剧评同款玻璃按钮（PeekPro _buildInlineZhuijuButton：event_available 18dp + 16sp 白 85%） */
@Composable
private fun InlineGlassButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        color = Color.White.copy(alpha = 0.08f),
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(0.5.dp, Color.White.copy(alpha = 0.12f)),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        // 三个玻璃按钮并排后给左侧播放键留宽度：字号 14 / 图标 16 / 内边距 12
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.85f))
        }
    }
}

@Composable
private fun Style2ActionBar(
    state: TmdbDetailUiState,
    vm: TmdbDetailViewModel,
    hasVod: Boolean,
    canShowEpisodes: Boolean,
    onPlay: () -> Unit,
    onEditMatch: () -> Unit,
    onEpisodes: () -> Unit,
    onZhuiju: () -> Unit = {},
    onDouban: () -> Unit = {},
    onRefreshArtwork: () -> Unit,
) {
    val season = state.featuredSeason
    Row(verticalAlignment = Alignment.CenterVertically) {
        // 白色播放胶囊
        Surface(
            color = Color.White,
            shape = RoundedCornerShape(26.dp),
            modifier = Modifier
                .weight(1f)
                .height(52.dp)
                .clickable(onClick = onPlay),
        ) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.Black.copy(alpha = 0.87f), modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(6.dp))
                Column {
                    Text(
                        "播放",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.Black.copy(alpha = 0.87f),
                    )
                    if (!vm.isMovie && season != null && season.episodes.isNotEmpty()) {
                        Text(
                            "第 ${season.seasonNumber} 季 · ${season.episodes.size} 集",
                            fontSize = 11.sp,
                            color = Color.Black.copy(alpha = 0.5f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        // 图标胶囊
        Surface(
            color = Color.White.copy(alpha = 0.12f),
            shape = RoundedCornerShape(26.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
        ) {
            Row(
                Modifier.height(52.dp).padding(horizontal = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                if (hasVod) CircleIconButton(Icons.Rounded.Search, "编辑匹配", onEditMatch)
                if (canShowEpisodes) {
                    CircleIconButton(Icons.Rounded.MoreHoriz, "选集", onEpisodes)
                    CircleIconButton(Icons.Rounded.EventAvailable, "追更", onZhuiju)
                    CircleIconButton(Icons.Rounded.RateReview, "剧评", onDouban)
                }
                CircleIconButton(Icons.Rounded.Refresh, "切换海报", onRefreshArtwork)
            }
        }
    }
}

@Composable
private fun CircleIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
) {
    // 34dp 紧凑圆钮：胶囊里塞了选集/追更/剧评后给左侧播放键留空间
    Box(
        Modifier
            .size(34.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(18.dp))
    }
}

// ---------- 样式二分集区 ----------

@Composable
private fun Style2EpisodesSection(state: TmdbDetailUiState, vm: TmdbDetailViewModel) {
    val seasons = (state.tv?.seasons ?: emptyList()).filter { it.seasonNumber > 0 }
    if (state.featuredSeasonLoading && state.featuredSeason == null) {
        SectionTitle(if (seasons.isEmpty()) "分集" else (seasons.maxByOrNull { it.seasonNumber }?.name ?: "分集"))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            repeat(3) {
                Column {
                    Box(
                        Modifier
                            .width(240.dp)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.06f)),
                    )
                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.width(148.dp).height(14.dp).clip(RoundedCornerShape(7.dp)).background(Color.White.copy(alpha = 0.06f)))
                }
            }
        }
        return
    }
    val season = state.featuredSeason ?: return
    if (season.episodes.isEmpty()) return
    val title = season.name?.trim()?.takeIf { it.isNotEmpty() } ?: "第 ${season.seasonNumber} 季"

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(title)
            if (seasons.size > 1) {
                var pickerOpen by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { pickerOpen = true }, modifier = Modifier.offset(y = (-6).dp)) {
                        Icon(Icons.Rounded.ExpandMore, contentDescription = "选择季", tint = Color.White, modifier = Modifier.size(22.dp))
                    }
                    if (pickerOpen) {
                        SeasonPickerDropdown(
                            seasons = seasons,
                            current = season.seasonNumber,
                            onDismiss = { pickerOpen = false },
                            onSelect = {
                                pickerOpen = false
                                vm.selectSeason(it)
                            },
                        )
                    }
                }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(season.episodes) { ep ->
                EpisodeCard(ep)
            }
        }
    }
}

@Composable
internal fun SeasonPickerDropdown(
    seasons: List<TmdbSeasonSummary>,
    current: Int,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    // PeekPro _showStyle2SeasonPicker：深色 0xFF1C1C1E 底部小抽屉，白字 + 浅蓝对勾
    ModalBottomSheetDialog(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 8.dp, bottom = 8.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.24f)),
            )
            Text(
                "选择季",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 8.dp),
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 8.dp),
            ) {
                seasons.sortedBy { it.seasonNumber }.forEachIndexed { index, s ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(s.seasonNumber) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                s.name ?: "第 ${s.seasonNumber} 季",
                                color = Color.White,
                                fontWeight = if (s.seasonNumber == current) FontWeight.SemiBold else FontWeight.Normal,
                                fontSize = 15.sp,
                            )
                            val sub = listOfNotNull(
                                s.airDate?.take(4)?.takeIf { it.isNotEmpty() },
                                s.episodeCount?.let { "$it 集" },
                            ).joinToString(" · ")
                            if (sub.isNotEmpty()) {
                                Text(sub, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
                            }
                        }
                        if (s.seasonNumber == current) {
                            Icon(Icons.Rounded.Star, contentDescription = null, tint = Color(0xFF4FC3F7))
                        }
                    }
                    if (index != seasons.lastIndex) {
                        Box(
                            Modifier
                                .padding(horizontal = 16.dp)
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(Color.White.copy(alpha = 0.06f)),
                        )
                    }
                }
            }
        }
    }
}

/** PeekPro 季选择抽屉容器：深色 0xFF1C1C1E、顶部圆角 16、内容自适应高度 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ModalBottomSheetDialog(
    onDismiss: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        dragHandle = null,
        containerColor = Color(0xFF1C1C1E),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
    ) {
        Column(content = content)
    }
}

@Composable
private fun EpisodeCard(ep: TmdbEpisodeDetail) {
    val still = TmdbApi.getImageUrl(ep.stillPath, "w780")
    val header = if (!ep.name.isNullOrEmpty()) "E%02d · %s".format(ep.episodeNumber ?: 0, ep.name) else "E%02d".format(ep.episodeNumber ?: 0)
    val subtitle = when {
        !ep.overview.isNullOrEmpty() -> ep.overview
        else -> listOfNotNull(
            ep.airDate?.takeIf { it.isNotEmpty() },
            ep.runtime?.let { "$it 分钟" },
            ep.voteAverage?.takeIf { it > 0 }?.let { "TMDB %.1f".format(it) },
        ).joinToString(" · ")
    }
    Column(Modifier.width(240.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center,
        ) {
            if (still.isNotEmpty()) {
                AsyncImage(model = rememberPicModel(still), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(Icons.Rounded.LiveTv, contentDescription = null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(30.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(header, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (subtitle.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(subtitle, fontSize = 11.5.sp, lineHeight = 16.sp, color = Color.White.copy(alpha = 0.65f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ---------- 内容区块 ----------

@Composable
private fun ContentSections(
    state: TmdbDetailUiState,
    vm: TmdbDetailViewModel,
    isMovie: Boolean,
    hasVod: Boolean,
    onOpenPerson: (Int) -> Unit,
    onOpenSeason: (Int, Int) -> Unit,
    onOpenItem: (Int, Boolean) -> Unit,
) {
    var index = 0
    Column {
        // 只有非电影且无关联影片时显示季度列表
        if (!isMovie && !hasVod) {
            TmdbStaggeredReveal(index = index++) {
                SeasonsList(state, onOpenSeason)
            }
        }
        TmdbStaggeredReveal(index = index++) {
            CastList(state, onOpenPerson)
        }
        TmdbStaggeredReveal(index = index++) {
            CrewList(state, onOpenPerson)
        }
        TmdbStaggeredReveal(index = index++) {
            ImagesList(state)
        }
        TmdbStaggeredReveal(index = index++) {
            RecsList(state, isMovie, onOpenItem)
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        title,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.5.sp,
        color = Color.White,
        modifier = Modifier.padding(bottom = 12.dp),
    )
}

/** 演职人员：90dp 圆形头像 + 姓名 + 角色，横滑 */
@Composable
private fun CastList(state: TmdbDetailUiState, onOpenPerson: (Int) -> Unit) {
    val cast = state.credits?.cast.orEmpty()
    if (cast.isEmpty()) return
    Column {
        SectionTitle("演职人员")
        LazyRow(Modifier.height(160.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(cast) { actor ->
                Column(
                    Modifier
                        .width(100.dp)
                        .clickable { onOpenPerson(actor.id) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AvatarImage(
                        url = TmdbApi.getImageUrl(actor.profilePath, "w185"),
                        size = 90,
                        name = actor.name,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        actor.name,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        actor.character.orEmpty(),
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
fun AvatarImage(url: String, size: Int, name: String) {
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF455A64), Color(0xFF263238)),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNotEmpty()) {
            AsyncImage(
                model = rememberPicModel(url),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                name.take(1).uppercase(),
                fontSize = (size * 0.31f).sp,
                fontWeight = FontWeight.Light,
                color = Color.White.copy(alpha = 0.7f),
            )
        }
    }
}

/** 主创团队：Director/Writer/Producer，80dp 圆形头像 */
@Composable
private fun CrewList(state: TmdbDetailUiState, onOpenPerson: (Int) -> Unit) {
    val important = state.credits?.crew.orEmpty()
        .filter { it.job in listOf("Director", "Writer", "Producer") }
        .take(10)
    if (important.isEmpty()) return
    Column {
        SectionTitle("主创团队")
        LazyRow(Modifier.height(160.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(important) { member ->
                Column(
                    Modifier
                        .width(100.dp)
                        .clickable { onOpenPerson(member.id) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AvatarImage(
                        url = TmdbApi.getImageUrl(member.profilePath, "w185"),
                        size = 80,
                        name = member.name,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(member.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    Text(member.job.orEmpty(), fontSize = 12.sp, color = Color.White.copy(alpha = 0.7f), maxLines = 1, textAlign = TextAlign.Center)
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

/** 季度列表（无关联影片时） */
@Composable
private fun SeasonsList(state: TmdbDetailUiState, onOpenSeason: (Int, Int) -> Unit) {
    val tv = state.tv ?: return
    val seasons = tv.seasons
    if (seasons.isEmpty()) return
    Column {
        SectionTitle("季度")
        LazyRow(Modifier.height(260.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(seasons) { season ->
                Column(
                    Modifier
                        .width(150.dp)
                        .clickable { onOpenSeason(tv.id, season.seasonNumber) },
                ) {
                    PosterImage(
                        url = TmdbApi.getImageUrl(season.posterPath, "w780"),
                        width = 150,
                        height = 225,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        season.name ?: "第 ${season.seasonNumber} 季",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
fun PosterImage(url: String, width: Int, height: Int) {
    Box(
        Modifier
            .size(width = width.dp, height = height.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF2A2A2E)),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNotEmpty()) {
            AsyncImage(
                model = rememberPicModel(url),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                Icons.Rounded.Movie,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.4f),
                modifier = Modifier.size(48.dp),
            )
        }
    }
}

/** 精彩剧照：320x180 */
@Composable
private fun ImagesList(state: TmdbDetailUiState) {
    val images = state.images?.backdrops.orEmpty().take(10)
    if (images.isEmpty()) return
    Column {
        SectionTitle("精彩剧照")
        LazyRow(Modifier.height(180.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(images) { img ->
                Box(
                    Modifier
                        .size(width = 320.dp, height = 180.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF2A2A2E)),
                ) {
                    AsyncImage(
                        model = rememberPicModel(TmdbApi.getImageUrl(img.filePath, "w780")),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

/** 猜你喜欢：140x210 海报 + 标题 */
@Composable
private fun RecsList(state: TmdbDetailUiState, isMovieType: Boolean, onOpenItem: (Int, Boolean) -> Unit) {
    val recs = state.recommendations?.results.orEmpty()
    if (recs.isEmpty()) return
    Column {
        SectionTitle("猜你喜欢")
        LazyRow(Modifier.height(240.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(recs) { item ->
                Column(
                    Modifier
                        .width(140.dp)
                        .clickable { onOpenItem(item.id, isMovieType) },
                ) {
                    PosterImage(
                        url = TmdbApi.getImageUrl(item.posterPath, "w780"),
                        width = 140,
                        height = 210,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        item.displayTitle,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

// ---------- 错误页 ----------

@Composable
private fun TmdbErrorView(
    error: String,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    onSkip: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(Color(0xFF16181D)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 32.dp)) {
            Icon(
                Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = scheme.error,
                modifier = Modifier.size(64.dp),
            )
            Spacer(Modifier.height(20.dp))
            Text("TMDB 信息加载失败", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(Modifier.height(12.dp))
            Text(error, fontSize = 13.sp, color = Color.White.copy(alpha = 0.6f), textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Surface(
                    color = Color.Transparent,
                    shape = RoundedCornerShape(20.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.4f)),
                    modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onRetry),
                ) {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("重试", color = Color.White)
                    }
                }
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onBack),
                ) {
                    Text("返回", color = Color.Black, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
                }
            }
            if (onSkip != null) {
                Spacer(Modifier.height(16.dp))
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(onClick = onSkip),
                ) {
                    Text(
                        "跳过，进入播放详情",
                        color = Color.Black,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
}
