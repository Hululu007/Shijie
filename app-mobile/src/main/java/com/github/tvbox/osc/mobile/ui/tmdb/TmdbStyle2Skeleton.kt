package com.github.tvbox.osc.mobile.ui.tmdb

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Style2SkeletonBackground = Color(0xFF191A1C)
private val Style2SkeletonLine = Color.White.copy(alpha = 20f / 255f)
private val Style2SkeletonArtwork = Color.White.copy(alpha = 18f / 255f)

/** The loading state uses the same geometry as the native style-two page. */
@Composable
internal fun TmdbStyle2Skeleton(
    landscape: Boolean,
    screenWidth: Dp,
    screenHeight: Dp,
    showEpisodes: Boolean = true,
    secondaryActionCount: Int = if (showEpisodes) 2 else 1,
    onBack: (() -> Unit)? = null,
    title: String? = null,
) {
    val metrics = tmdbStyle2LayoutMetrics(screenWidth, screenHeight, landscape)
    val contentLimit = metrics.contentLimit
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val insets = tmdbStyle2ContentInsets(landscape)
    val safeTop = with(density) { insets.getTop(density).toDp() }
    val safeLeft = with(density) { insets.getLeft(density, direction).toDp() }
    val safeRight = with(density) { insets.getRight(density, direction).toDp() }
    val compact = landscape && screenHeight < 420.dp
    val gutter = metrics.episodeSidePadding
    val pulse = rememberInfiniteTransition(label = "style2LoadingPulse").animateFloat(
        initialValue = .68f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1_600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "style2LoadingOpacity",
    )

    Box(
        Modifier.fillMaxSize()
            .background(Style2SkeletonBackground)
            .testTag("tmdb-style2-loading")
            .semantics { contentDescription = "正在加载详情" },
    ) {
        Column(
            Modifier.align(Alignment.TopCenter).widthIn(max = contentLimit).fillMaxSize()
                .background(Style2SkeletonBackground).verticalScroll(rememberScrollState()),
        ) {
            BoxWithConstraints(
                Modifier.fillMaxWidth().heightIn(min = if (landscape) tmdbStyle2LandscapeHeroHeight(screenHeight) else 0.dp),
            ) {
                val shellWidth = maxWidth
                val infoWidth = (shellWidth * .4f).coerceIn(400.dp, 520.dp)
                val infoModifier = if (landscape) {
                    Modifier.align(Alignment.BottomStart)
                        .padding(
                            start = gutter + safeLeft,
                            end = gutter + safeRight,
                            top = (if (compact) 64.dp else 76.dp) + safeTop + Style2LandscapeHeroOffset,
                            bottom = if (compact) 16.dp else (screenHeight * .025f).coerceIn(16.dp, 24.dp),
                        )
                        .width(infoWidth)
                } else {
                    Modifier.align(Alignment.TopCenter).widthIn(max = metrics.portraitHeroInfoMaxWidth).fillMaxWidth()
                        .padding(top = metrics.portraitHeroTopPadding)
                        .padding(horizontal = if (metrics.widePortrait) metrics.bodySidePadding else 12.dp)
                }
                Style2SkeletonHeroInfo(infoModifier, landscape, compact, secondaryActionCount, title, pulse)
            }
            if (showEpisodes) {
                Style2SkeletonEpisodes(
                    landscape = landscape,
                    metrics = metrics,
                    shellWidth = minOf(screenWidth, contentLimit),
                    sideStart = gutter + if (landscape) safeLeft else 0.dp,
                    sideEnd = gutter + if (landscape) safeRight else 0.dp,
                    pulse = pulse,
                )
            }
            Spacer(Modifier.height(if (landscape) 64.dp else 96.dp))
        }

        val navGutter = metrics.navGutter
        Row(
            Modifier.align(Alignment.TopCenter).widthIn(max = contentLimit).fillMaxWidth()
                .windowInsetsPadding(insets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(start = navGutter, end = navGutter, top = 9.dp, bottom = 8.dp),
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape)
                    .background(Color.White.copy(alpha = .14f))
                    .border(1.dp, Color.White.copy(alpha = .32f), CircleShape)
                    .then(if (onBack != null) Modifier.clickable(onClick = onBack) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(20.dp).semantics { contentDescription = "返回" }) {
                    val path = Path().apply {
                        moveTo(size.width * 15f / 24f, size.height * 18f / 24f)
                        lineTo(size.width * 9f / 24f, size.height * 12f / 24f)
                        lineTo(size.width * 15f / 24f, size.height * 6f / 24f)
                    }
                    drawPath(path, Color.White, style = Stroke(width = 2.2f * size.width / 24f, cap = StrokeCap.Round))
                }
            }
        }
    }
}

@Composable
private fun Style2SkeletonHeroInfo(
    modifier: Modifier,
    landscape: Boolean,
    compact: Boolean,
    secondaryActionCount: Int,
    title: String?,
    pulse: State<Float>,
) {
    val alignment = if (landscape) Alignment.Start else Alignment.CenterHorizontally
    val boxAlignment = if (landscape) Alignment.CenterStart else Alignment.Center
    Column(modifier.testTag("tmdb-style2-loading-hero"), horizontalAlignment = alignment) {
        Box(
            Modifier.fillMaxWidth().height(if (compact) 60.dp else 84.dp),
            contentAlignment = if (landscape) Alignment.BottomStart else Alignment.BottomCenter,
        ) {
            val knownTitle = title?.trim()?.takeIf(String::isNotEmpty)
            if (knownTitle != null) {
                Text(knownTitle, color = Color.White.copy(alpha = .92f), fontSize = 30.sp,
                    fontWeight = FontWeight.Bold, lineHeight = 34.5.sp, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, textAlign = if (landscape) TextAlign.Start else TextAlign.Center,
                    modifier = Modifier.fillMaxWidth())
            } else Style2SkeletonBlock(Modifier.size(150.dp, 18.dp), pulse)
        }
        Box(
            Modifier.fillMaxWidth().padding(top = if (compact) 6.dp else 10.dp).height(20.dp),
            contentAlignment = boxAlignment,
        ) { Style2SkeletonBlock(Modifier.size(140.dp, 10.dp), pulse) }
        if (!landscape) Style2SkeletonActions(secondaryActionCount, landscape, compact)
        Box(
            Modifier.fillMaxWidth().padding(top = if (compact) 5.dp else 7.dp).height(16.dp),
            contentAlignment = if (landscape) Alignment.TopStart else Alignment.TopCenter,
        ) { Style2SkeletonBlock(Modifier.padding(top = 3.dp).size(38.dp, 9.dp), pulse) }
        Column(
            Modifier.fillMaxWidth().padding(top = if (compact) 6.dp else 10.dp).height(40.dp),
        ) {
            Style2SkeletonBlock(Modifier.fillMaxWidth().padding(top = 5.dp).height(10.dp), pulse)
            Style2SkeletonBlock(Modifier.fillMaxWidth(.75f).padding(top = 15.dp).height(10.dp), pulse)
        }
        Box(
            Modifier.fillMaxWidth().padding(top = if (compact) 8.dp else 12.dp).height(16.dp),
            contentAlignment = boxAlignment,
        ) { Style2SkeletonBlock(Modifier.size(44.dp, 10.dp), pulse) }
        if (landscape) Style2SkeletonActions(secondaryActionCount, landscape, compact)
    }
}

@Composable
private fun Style2SkeletonActions(count: Int, landscape: Boolean, compact: Boolean) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = if (compact) 8.dp else 12.dp)) {
        val cells = count.coerceAtLeast(0)
        val secondaryWidth = if (cells > 0) minOf((cells * 39).dp, (maxWidth - 100.dp).coerceAtLeast(40.dp)) else 0.dp
        val playWidth = (maxWidth - secondaryWidth - if (cells > 0) 12.dp else 0.dp).coerceIn(88.dp, 180.dp)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = if (landscape) Arrangement.Start else Arrangement.Center,
        ) {
            val capsule = RoundedCornerShape(24.dp)
            Row(
                Modifier.width(playWidth).height(44.dp).clip(capsule)
                    .background(Color.White.copy(alpha = 32f / 255f))
                    .border(1.dp, Color.White.copy(alpha = 32f / 255f), capsule),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Style2SkeletonLoadingSpinner(Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("加载中", color = Color.White.copy(alpha = .92f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            if (cells > 0) {
                Spacer(Modifier.width(12.dp))
                Canvas(
                    Modifier.width(secondaryWidth).height(44.dp).clip(capsule)
                        .background(Color.White.copy(alpha = 32f / 255f))
                        .border(1.dp, Color.White.copy(alpha = 32f / 255f), capsule),
                ) {
                    for (index in 1 until cells) {
                        val x = 39.dp.toPx() * index
                        if (x < size.width) drawLine(
                            Color.White.copy(alpha = 28f / 255f),
                            Offset(x, (size.height - 17.dp.toPx()) / 2),
                            Offset(x, (size.height + 17.dp.toPx()) / 2),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Style2SkeletonEpisodes(landscape: Boolean, metrics: Style2LayoutMetrics, shellWidth: Dp, sideStart: Dp, sideEnd: Dp, pulse: State<Float>) {
    val cardWidth = metrics.episodeCardWidth(shellWidth, landscape)
    val gap = metrics.episodeCardGap(shellWidth, landscape)
    Column(Modifier.fillMaxWidth().padding(top = if (landscape) 12.dp else 21.dp).testTag("tmdb-style2-loading-episodes")) {
        // The initial season label is invisible until TMDB supplies the season list.
        Spacer(Modifier.height(28.dp))
        Row(
            Modifier.fillMaxWidth().padding(start = sideStart, end = sideEnd, top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            repeat(3) {
                Style2SkeletonBlock(Modifier.size(52.dp, 28.dp), pulse, radius = 14.dp, color = Style2SkeletonArtwork)
            }
        }
        val placeholderCount = kotlin.math.ceil((shellWidth - sideStart - sideEnd + gap) / (cardWidth + gap)).toInt().coerceIn(2, 5)
        LazyRow(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            contentPadding = PaddingValues(start = sideStart, end = sideEnd, top = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(gap),
            userScrollEnabled = false,
        ) {
            items(placeholderCount) {
                Column(Modifier.width(cardWidth)) {
                    Style2SkeletonBlock(Modifier.fillMaxWidth().aspectRatio(16f / 9f), pulse,
                        radius = 10.dp, color = Style2SkeletonArtwork)
                    Style2SkeletonBlock(Modifier.padding(top = 7.dp).fillMaxWidth(.45f).height(12.dp), pulse)
                    Box(Modifier.fillMaxWidth().padding(top = 2.dp).height(26.dp)) {
                        Style2SkeletonBlock(Modifier.fillMaxWidth(.8f).height(9.dp), pulse)
                    }
                }
            }
        }
    }
}

/** Reading the shared pulse here only invalidates drawing, without recomposing the page. */
@Composable
private fun Style2SkeletonBlock(modifier: Modifier, pulse: State<Float>, radius: Dp = 4.dp, color: Color = Style2SkeletonLine) {
    Box(modifier.drawBehind {
        drawRoundRect(color.copy(alpha = color.alpha * pulse.value), cornerRadius = CornerRadius(radius.toPx()))
    })
}

@Composable
private fun Style2SkeletonLoadingSpinner(modifier: Modifier) {
    val rotation = rememberInfiniteTransition(label = "style2LoadingSpinner").animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1_100, easing = LinearEasing)),
        label = "style2LoadingRotation",
    )
    Canvas(modifier) {
        val strokeWidth = 2.dp.toPx()
        drawArc(Color.White.copy(alpha = .88f), startAngle = rotation.value - 90f, sweepAngle = 245f,
            useCenter = false, topLeft = Offset(strokeWidth / 2, strokeWidth / 2),
            size = androidx.compose.ui.geometry.Size(size.width - strokeWidth, size.height - strokeWidth),
            style = Stroke(strokeWidth, cap = StrokeCap.Round))
    }
}
