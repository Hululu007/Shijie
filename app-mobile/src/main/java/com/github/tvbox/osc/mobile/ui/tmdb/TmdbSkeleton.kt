package com.github.tvbox.osc.mobile.ui.tmdb

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * TMDB 骨架屏光泽块，一比一移植 PeekPro TmdbShimmer：
 * 1.6s 线性循环，高光带 0.6 宽从左扫到右，斜角 (-1,-0.35)->(1,0.35)。
 * 注意 PeekPro 的 begin/end 是 Alignment（按盒子比例），Compose 的
 * Brush.linearGradient start/end 是像素坐标——必须在 drawBehind 里按
 * 实际尺寸换算，写死 Offset 会让渐变轴只有 1px、高光带不可见。
 */
@Composable
fun TmdbShimmer(
    width: Dp? = null,
    height: Dp = 14.dp,
    radius: Dp = 8.dp,
    circle: Boolean = false,
    baseColor: Color = Color.White.copy(alpha = 0.06f),
    highlightColor: Color = Color.White.copy(alpha = 0.16f),
    modifier: Modifier = Modifier,
    fillSize: Boolean = false,
) {
    val transition = rememberInfiniteTransition(label = "tmdbShimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "tmdbShimmerProgress",
    )
    val t = -0.4f + progress * 1.8f
    val stops = arrayOf(
        (t - 0.3f).coerceIn(0f, 1f) to baseColor,
        t.coerceIn(0f, 1f) to highlightColor,
        (t + 0.3f).coerceIn(0f, 1f) to baseColor,
    )
    val shape = if (circle) CircleShape else RoundedCornerShape(radius)
    val sizeModifier = if (fillSize) {
        Modifier.fillMaxSize()
    } else {
        Modifier
            .then(if (width != null) Modifier.width(width) else Modifier)
            .height(height)
    }
    Box(
        modifier
            .then(sizeModifier)
            .clip(shape)
            .drawBehind {
                drawRect(
                    Brush.linearGradient(
                        colorStops = stops,
                        start = Offset(0f, size.height * 0.325f),
                        end = Offset(size.width, size.height * 0.675f),
                    ),
                )
            },
    )
}

/** 宽度按比例的行骨架（FractionallySizedBox + centerLeft 等效），PeekPro _line 本身是光泽块 */
@Composable
private fun ShimmerLine(factor: Float, height: Dp, radius: Dp = 6.dp) {
    Box(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth(factor)
                .align(Alignment.CenterStart),
        ) {
            TmdbShimmer(height = height, radius = radius)
        }
    }
}

@Composable
private fun ChipRow(widths: List<Dp>) {
    Row {
        widths.forEach { w ->
            TmdbShimmer(width = w, height = 16.dp, radius = 8.dp)
            Spacer(Modifier.width(8.dp))
        }
    }
}

@Composable
private fun Paragraph(lines: Int, lineHeight: Dp) {
    val factors = listOf(1.0f, 0.96f, 0.9f, 0.62f)
    Column {
        repeat(lines) { i ->
            ShimmerLine(factors[i % factors.size], lineHeight - 6.dp)
            if (i != lines - 1) Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun SectionTitleSkeleton() {
    TmdbShimmer(width = 88.dp, height = 20.dp, radius = 8.dp)
    Spacer(Modifier.height(12.dp))
}

/** 横滑区骨架：演员/剧照/推荐三段（PeekPro _buildSections） */
@Composable
private fun SectionsSkeleton() {
    Column {
        SectionTitleSkeleton()
        Row {
            repeat(5) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    TmdbShimmer(width = 90.dp, height = 90.dp, circle = true)
                    Spacer(Modifier.height(10.dp))
                    TmdbShimmer(width = 72.dp, height = 12.dp, radius = 6.dp)
                    Spacer(Modifier.height(6.dp))
                    TmdbShimmer(width = 52.dp, height = 10.dp, radius = 5.dp)
                }
                Spacer(Modifier.width(16.dp))
            }
        }
        Spacer(Modifier.height(32.dp))
        SectionTitleSkeleton()
        Row {
            repeat(3) {
                TmdbShimmer(width = 320.dp, height = 180.dp, radius = 12.dp)
                Spacer(Modifier.width(16.dp))
            }
        }
        Spacer(Modifier.height(32.dp))
        SectionTitleSkeleton()
        Row {
            repeat(4) {
                Column {
                    TmdbShimmer(width = 140.dp, height = 210.dp, radius = 16.dp)
                    Spacer(Modifier.height(8.dp))
                    TmdbShimmer(width = 104.dp, height = 12.dp, radius = 6.dp)
                }
                Spacer(Modifier.width(16.dp))
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun EpisodeRowSkeleton(cardWidth: Dp, headerGap: Dp = 12.dp) {
    val thumbH = cardWidth * 9f / 16f
    Column {
        TmdbShimmer(width = 132.dp, height = 20.dp, radius = 9.dp)
        Spacer(Modifier.height(headerGap))
        Row {
            repeat(3) {
                Column {
                    TmdbShimmer(width = cardWidth, height = thumbH, radius = 12.dp)
                    Spacer(Modifier.height(12.dp))
                    TmdbShimmer(width = cardWidth * 0.62f, height = 14.dp, radius = 7.dp)
                    Spacer(Modifier.height(10.dp))
                    TmdbShimmer(width = cardWidth * 0.86f, height = 11.dp, radius = 6.dp)
                }
                Spacer(Modifier.width(14.dp))
            }
        }
    }
}

@Composable
private fun TopBarSkeleton() {
    Row(
        Modifier
            .statusBarsPadding()
            .padding(start = 12.dp, top = 8.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TmdbShimmer(width = 40.dp, height = 40.dp, circle = true)
        Spacer(Modifier.weight(1f))
        TmdbShimmer(width = 34.dp, height = 34.dp, circle = true)
        Spacer(Modifier.width(8.dp))
        TmdbShimmer(width = 34.dp, height = 34.dp, circle = true)
        Spacer(Modifier.width(8.dp))
        TmdbShimmer(width = 34.dp, height = 34.dp, circle = true)
    }
}

/**
 * TMDB 详情页骨架。手机端两个变体（样式一/样式二），
 * 结构按 PeekPro TmdbDetailSkeleton.variantFor(width<=900)。
 */
@Composable
fun TmdbDetailSkeleton(
    style2: Boolean,
    screenWidth: Dp,
    screenHeight: Dp,
) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (!style2) {
            // 与详情页英雄图同高：横屏占屏高 78%
            val heroHeight = if (screenWidth > screenHeight) screenHeight * 0.78f
            else minOf(maxOf(screenHeight * 0.72f, screenWidth * 1.5f), screenHeight * 0.88f)
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().height(heroHeight)) {
                    // 主视觉位：整块扫光占位（PeekPro _heroBlock：base 5% / highlight 13%）
                    TmdbShimmer(
                        radius = 0.dp,
                        baseColor = Color.White.copy(alpha = 0.05f),
                        highlightColor = Color.White.copy(alpha = 0.13f),
                        fillSize = true,
                    )
                    Column(Modifier.fillMaxSize()) {
                        TopBarSkeleton()
                        Spacer(Modifier.weight(1f))
                        Column(Modifier.padding(horizontal = 20.dp)) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Box(Modifier.weight(1f).fillMaxWidth(0.86f)) { ShimmerLine(1f, 32.dp, 10.dp) }
                                Spacer(Modifier.width(12.dp))
                                TmdbShimmer(width = 58.dp, height = 32.dp, radius = 10.dp)
                            }
                            Spacer(Modifier.height(12.dp))
                            ChipRow(listOf(58.dp, 66.dp, 46.dp))
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Column(Modifier.padding(horizontal = 20.dp)) {
                    TmdbShimmer(width = 220.dp, height = 52.dp, radius = 16.dp)
                }
                Spacer(Modifier.height(16.dp))
                Column(Modifier.padding(horizontal = 20.dp)) { ShimmerLine(0.55f, 15.dp) }
                Spacer(Modifier.height(16.dp))
                Column(Modifier.padding(horizontal = 20.dp)) { Paragraph(4, 22.dp) }
                Spacer(Modifier.height(24.dp))
                Column(Modifier.padding(horizontal = 20.dp)) { SectionsSkeleton() }
                Spacer(Modifier.height(40.dp))
            }
        } else {
            val heroHeight = (screenHeight * 0.5f).coerceIn(380.dp, 480.dp)
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().height(heroHeight)) {
                    TmdbShimmer(
                        radius = 0.dp,
                        baseColor = Color.White.copy(alpha = 0.05f),
                        highlightColor = Color.White.copy(alpha = 0.13f),
                        fillSize = true,
                    )
                    Column(Modifier.fillMaxSize()) {
                        TopBarSkeleton()
                        Spacer(Modifier.weight(1f))
                        Box(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp)) {
                            ShimmerLine(0.72f, 34.dp, 10.dp)
                        }
                    }
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, top = 6.dp, end = 20.dp, bottom = 36.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { ChipRow(listOf(64.dp, 72.dp, 52.dp)) }
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { ShimmerLine(0.5f, 15.dp) }
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        TmdbShimmer(width = 320.dp, height = 50.dp, radius = 14.dp)
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        repeat(3) {
                            TmdbShimmer(width = 40.dp, height = 40.dp, circle = true)
                            if (it != 2) Spacer(Modifier.width(12.dp))
                        }
                    }
                    Spacer(Modifier.height(28.dp))
                    Paragraph(3, 23.dp)
                    Spacer(Modifier.height(16.dp))
                    EpisodeRowSkeleton((screenWidth * 0.62f).coerceIn(230.dp, 320.dp))
                    Spacer(Modifier.height(34.dp))
                    SectionsSkeleton()
                }
            }
        }
    }
}
