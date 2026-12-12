package com.github.tvbox.osc.mobile.ext.zhuiju.recommend.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ext.zhuiju.recommend.RecommendItem
import com.github.tvbox.osc.mobile.ui.image.rememberPicModelFade
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.absoluteValue

private const val HERO_AUTO_MS = 6000L

/**
 * 竖屏宽幕轮播：整页等宽，固定对称内边距，不露邻页、不随滑动缩放。
 * 16:10 画幅只保留克制的小尺寸字标与单行元信息，简介留给详情页。
 * Logo 固定高度且同时限制宽度，避免横字标、竖字标改变卡片视觉重心。
 */
@Composable
internal fun EmbyPortraitHero(
    items: List<RecommendItem>,
    loading: Boolean,
    index: Int,
    atmosphere: PrismAtmosphere,
    horizontalPad: Dp,
    onSelect: (Int) -> Unit,
    onOpen: (RecommendItem) -> Unit,
) {
    val c = Prism.colors
    val cardShape = RoundedCornerShape(22.dp)

    if (items.isEmpty()) {
        if (loading) {
            PrismShimmer(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPad)
                    .aspectRatio(16f / 10f),
                shape = cardShape,
            )
        }
        return
    }

    val pager = rememberPagerState(
        initialPage = index.coerceIn(0, items.lastIndex),
        pageCount = { items.size },
    )
    val scope = rememberCoroutineScope()
    val isDragged by pager.interactionSource.collectIsDraggedAsState()

    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { settled ->
            if (settled in items.indices) onSelect(settled)
        }
    }

    LaunchedEffect(pager.settledPage, isDragged, items.size) {
        if (items.size <= 1 || isDragged) return@LaunchedEffect
        delay(HERO_AUTO_MS)
        val next = (pager.settledPage + 1) % items.size
        pager.animateScrollToPage(next, animationSpec = tween(520))
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HorizontalPager(
            state = pager,
            // Each full-width page owns the same inset. First/middle/last pages share
            // identical bounds, with no contentPadding/edge-peek asymmetry.
            contentPadding = PaddingValues(0.dp),
            pageSpacing = 0.dp,
            beyondViewportPageCount = 1,
            key = { items[it].id },
            modifier = Modifier.fillMaxWidth().clipToBounds(),
        ) { page ->
            val slide = items[page]
            val meta = remember(slide.id) { parseItemMeta(slide) }
            val score = slide.doubanRating?.takeIf { it > 0 } ?: slide.rating?.takeIf { it > 0 }
            val isDouban = slide.doubanRating != null && slide.doubanRating > 0

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPad)
                    .aspectRatio(16f / 10f)
                    .shadow(
                        elevation = if (c.isDark) 12.dp else 16.dp,
                        shape = cardShape,
                        ambientColor = atmosphere.primaryGlow.copy(alpha = if (c.isDark) 0.25f else 0.30f),
                        spotColor = c.shadowSpot,
                    )
                    .clip(cardShape)
                    .background(Color(0xFF14161F))
                    .border(0.65.dp, Color.White.copy(alpha = if (c.isDark) 0.16f else 0.28f), cardShape)
                    .clickable { onOpen(slide) },
            ) {
                // 16:9 原生无字高清剧照（黄金比例，零人脸过度放大裁切）
                AsyncImage(
                    model = rememberPicModelFade(slide.heroArtUrl()),
                    contentDescription = slide.title,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize(),
                )

                // 渐变集中在底部信息区域，主体画面不再因简介而大面积压暗。
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.50f to Color.Transparent,
                                0.78f to Color(0x760A0C12),
                                1f to Color(0xD90A0C12),
                            ),
                        ),
                )

                // 固定左下基线：小字标 + 评分/年份/类型，不叠简介。
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                ) {
                    EmbyHeroLogoOrTitle(item = slide, landscape = false)

                    Spacer(Modifier.height(8.dp))

                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (score != null) {
                            if (isDouban) {
                                Text(
                                    text = String.format(Locale.US, "豆瓣 %.1f", score),
                                    color = Color(0xFF42D185),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            } else {
                                Icon(Icons.Rounded.Star, null, tint = Color(0xFFF5BD55), modifier = Modifier.size(12.dp))
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    text = String.format(Locale.US, "%.1f", score),
                                    color = Color(0xFFF5BD55),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        val rest = listOfNotNull(
                            meta.year.takeIf { it.isNotEmpty() },
                            meta.genres.take(2).joinToString(" / ").takeIf { it.isNotEmpty() },
                        ).joinToString("  ·  ")
                        if (rest.isNotEmpty()) {
                            if (score != null) Text("  ·  ", color = Color.White.copy(alpha = 0.48f), fontSize = 11.5.sp)
                            Text(
                                text = rest,
                                color = Color.White.copy(alpha = 0.90f),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                }
            }
        }

        Spacer(Modifier.height(11.dp))

        // 置于干净浅/深画布上的极简胶囊指示点
        EmbyDotIndicators(
            count = items.size,
            activeIndex = pager.currentPage,
            onSelect = { target -> scope.launch { pager.animateScrollToPage(target, animationSpec = tween(420)) } },
        )
    }
}

/**
 * 横屏宽幕沉浸画廊轮播（Apple TV+ / Infuse Theater 级宽屏范式）：
 * - 彻底摒弃旧版「左侧死黑拼接块 + 右下缩略图挡画面」设计
 * - 真交互 HorizontalPager：主画面 100% 满幅无接缝高清剧照，左右两侧对称自然露出前/后一张影院画幅
 * - 仅在左下文字落点铺设柔和暗羽化保护官方透明 PNG Logo 与元信息，右侧与上半画面 100% 通透明亮
 * - 拖拽即时暂停自动轮播，底部居中极简胶囊指示点，浅/深双主题通透协调
 */
@Composable
internal fun EmbyLandscapeHero(
    items: List<RecommendItem>,
    loading: Boolean,
    index: Int,
    atmosphere: PrismAtmosphere,
    horizontalPad: Dp,
    onSelect: (Int) -> Unit,
    onOpen: (RecommendItem) -> Unit,
) {
    val c = Prism.colors
    val screenH = LocalConfiguration.current.screenHeightDp
    val stageH = (screenH * 0.56f).coerceIn(256f, 340f).dp
    val cardShape = RoundedCornerShape(22.dp)

    if (items.isEmpty()) {
        if (loading) {
            PrismShimmer(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPad)
                    .height(stageH),
                shape = cardShape,
            )
        }
        return
    }

    val pager = rememberPagerState(
        initialPage = index.coerceIn(0, items.lastIndex),
        pageCount = { items.size },
    )
    val scope = rememberCoroutineScope()
    val isDragged by pager.interactionSource.collectIsDraggedAsState()

    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { settled ->
            if (settled in items.indices) onSelect(settled)
        }
    }

    LaunchedEffect(pager.settledPage, isDragged, items.size) {
        if (items.size <= 1 || isDragged) return@LaunchedEffect
        delay(HERO_AUTO_MS)
        val next = (pager.settledPage + 1) % items.size
        pager.animateScrollToPage(next, animationSpec = tween(560))
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val peekPad = (maxWidth * 0.085f).coerceIn(52.dp, 124.dp)
            HorizontalPager(
                state = pager,
                contentPadding = PaddingValues(horizontal = peekPad),
                pageSpacing = 16.dp,
                beyondViewportPageCount = 2,
                modifier = Modifier.fillMaxWidth(),
            ) { page ->
                val slide = items[page]
                val meta = remember(slide.id) { parseItemMeta(slide) }
                val score = slide.doubanRating?.takeIf { it > 0 } ?: slide.rating?.takeIf { it > 0 }
                val isDouban = slide.doubanRating != null && slide.doubanRating > 0
                val offset = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(stageH)
                        .graphicsLayer {
                            val s = 1f - offset * 0.065f
                            scaleX = s
                            scaleY = s
                            alpha = 1f - offset * 0.44f
                        }
                        .shadow(
                            elevation = if (c.isDark) 12.dp else 18.dp,
                            shape = cardShape,
                            ambientColor = atmosphere.primaryGlow.copy(alpha = if (c.isDark) 0.24f else 0.28f),
                            spotColor = c.shadowSpot,
                        )
                        .clip(cardShape)
                        .background(Color(0xFF12151E))
                        .border(
                            width = 0.7.dp,
                            color = Color.White.copy(alpha = if (c.isDark) 0.16f else 0.30f),
                            shape = cardShape,
                        )
                        .clickable {
                            if (page == pager.currentPage) onOpen(slide)
                            else scope.launch { pager.animateScrollToPage(page, animationSpec = tween(460)) }
                        },
                ) {
                    // 100% 满幅宽幕剧照，绝无左右拼接黑边与断层线
                    AsyncImage(
                        model = rememberPicModelFade(slide.heroArtUrl()),
                        contentDescription = slide.title,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                        modifier = Modifier.fillMaxSize(),
                    )

                    // 克制柔光暗幕：仅柔和承托左下 Logo 与一行简介，保留右上与主体 100% 通透画质
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    0.42f to Color.Transparent,
                                    0.74f to Color(0x96080A12),
                                    1f to Color(0xDE080A12),
                                ),
                            )
                            .background(
                                Brush.horizontalGradient(
                                    0f to Color(0x9E080A12),
                                    0.38f to Color(0x4A080A12),
                                    0.64f to Color.Transparent,
                                ),
                            ),
                    )

                    // 左下角电影级排版：官方透明 Logo + 极简元信息 + 单行看点
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth(0.56f)
                            .padding(start = 28.dp, end = 16.dp, bottom = 22.dp),
                    ) {
                        EmbyHeroLogoOrTitle(item = slide, landscape = true)
                        Spacer(Modifier.height(9.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (score != null) {
                                if (isDouban) {
                                    Text(
                                        text = String.format(Locale.US, "豆瓣 %.1f", score),
                                        color = Color(0xFF42D185),
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                } else {
                                    Icon(Icons.Rounded.Star, null, tint = Color(0xFFF5BD55), modifier = Modifier.size(13.dp))
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        text = String.format(Locale.US, "%.1f", score),
                                        color = Color(0xFFF5BD55),
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                            val line = listOfNotNull(
                                meta.year.takeIf { it.isNotEmpty() },
                                meta.genres.take(2).joinToString(" / ").takeIf { it.isNotEmpty() },
                            ).joinToString("  ·  ")
                            if (line.isNotEmpty()) {
                                if (score != null) Text("  ·  ", color = Color.White.copy(alpha = 0.48f), fontSize = 12.sp)
                                Text(
                                    text = line,
                                    color = Color.White.copy(alpha = 0.92f),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        slide.description?.trim()?.takeIf { it.isNotBlank() }?.let { desc ->
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = desc,
                                color = Color.White.copy(alpha = 0.80f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        EmbyDotIndicators(
            count = items.size,
            activeIndex = pager.currentPage,
            onSelect = { target -> scope.launch { pager.animateScrollToPage(target, animationSpec = tween(440)) } },
        )
    }
}

@Composable
private fun EmbyHeroLogoOrTitle(item: RecommendItem, landscape: Boolean) {
    val logo = item.fullLogoPath
    var logoFailed by remember(item.id, logo) { mutableStateOf(false) }
    if (logo.isNotEmpty() && !logoFailed) {
        AsyncImage(
            model = rememberPicModelFade(logo),
            contentDescription = item.title,
            contentScale = ContentScale.Fit,
            alignment = Alignment.BottomStart,
            onError = { logoFailed = true },
            modifier = if (landscape) {
                Modifier.fillMaxWidth(0.74f).heightIn(max = 62.dp)
            } else {
                // Constrain both axes, not only height: wide wordmarks must stay small too.
                Modifier.fillMaxWidth(0.46f).height(34.dp)
            },
        )
    } else {
        Text(
            text = item.title,
            color = Color.White,
            fontSize = if (landscape) 28.sp else 19.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.4).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.70f),
                    offset = Offset(0f, 2f),
                    blurRadius = 10f,
                ),
            ),
        )
    }
}

@Composable
private fun EmbyDotIndicators(
    count: Int,
    activeIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val c = Prism.colors
    if (count <= 1) return
    val activeColor = c.textPrimary
    val idleColor = c.textPrimary.copy(alpha = 0.20f)
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { i ->
            val active = i == activeIndex
            val w by animateDpAsState(if (active) 18.dp else 5.dp, spring(0.76f, 440f), label = "embyDot")
            Box(
                modifier = Modifier
                    .height(4.dp)
                    .width(w)
                    .clip(CircleShape)
                    .background(if (active) activeColor else idleColor)
                    .clickable { onSelect(i) },
            )
        }
    }
}
