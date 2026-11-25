package com.github.tvbox.osc.mobile.ui.home.rfw

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import com.github.tvbox.osc.mobile.ui.image.rememberPicModelFade
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/*
 * peek.home 宿主组件，逐个对照 PeekPro 的 peek_custom_home.dart：
 * T4Image / PeekCarousel / PeekGlass / PeekImmersiveScaffold / PeekImmersiveHero /
 * PeekImmersiveBackdrop（PeekStickyGrid 在 RfwScroll.kt）。
 */

/** 宿主动作：轮播点开、轮播翻页同步取色、主题色占位 */
class RfwPeekHost(
    val onOpenRecommend: (Int) -> Unit = {},
    val onImmersivePage: (Int) -> Unit = {},
    /** surfaceContainerHigh，T4Image 的加载占位色 */
    val placeholderColor: Color = Color(0xFFECE6F0),
    val onSurfaceVariant: Color = Color(0xFF49454F),
    /** PeekGlass 的背景模糊来源；为空时只画着色和描边 */
    val hazeState: HazeState? = null,
)

val LocalRfwPeekHost = compositionLocalOf { RfwPeekHost() }

private val EaseOutCubic = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1.0f)

// ============================================================ T4Image

internal fun boxFitOf(name: String?): ContentScale? = when (name?.trim()?.lowercase()) {
    "contain" -> ContentScale.Fit
    "cover" -> ContentScale.Crop
    "fill" -> ContentScale.FillBounds
    "fitwidth", "fit_width" -> ContentScale.FillWidth
    "fitheight", "fit_height" -> ContentScale.FillHeight
    "none" -> ContentScale.None
    "scaledown", "scale_down" -> ContentScale.Inside
    else -> null
}

/** _peekAlignmentFromSource：只认这五个名字 */
internal fun peekAlignmentOf(name: String?): RAlign? = when (name?.trim()?.lowercase()) {
    "topcenter", "top_center" -> RAlign.TopCenter
    "center" -> RAlign.Center
    "bottomcenter", "bottom_center" -> RAlign.BottomCenter
    "centerleft", "center_left" -> RAlign.CenterLeft
    "centerright", "center_right" -> RAlign.CenterRight
    else -> null
}

@Composable
internal fun T4Image(e: RfwElement, modifier: Modifier) {
    // 扩展参数（壳子独有，PeekPro 没有）：
    //   fadeBottom  底部多高比例渐隐成透明（0~1），大图融进下面的沉浸背景色
    //   fadeLeft    左侧多宽比例渐隐（0~1），fadeLeftMin 是最左边保留的不透明度
    //   drift       缓慢推拉（Ken Burns），缩略图/静态渲染时不动
    val fadeBottom = (e.double("fadeBottom") ?: 0.0).toFloat().coerceIn(0f, 1f)
    val fadeLeft = (e.double("fadeLeft") ?: 0.0).toFloat().coerceIn(0f, 1f)
    val fadeLeftMin = (e.double("fadeLeftMin") ?: 0.0).toFloat().coerceIn(0f, 1f)
    val drift = e.bool("drift") == true && !LocalRfwStatic.current
    val outer = if (fadeBottom > 0f || fadeLeft > 0f || drift) {
        modifier.clipToBounds().edgeFade(fadeBottom, fadeLeft, fadeLeftMin)
    } else modifier
    T4ImageView(
        rawUrl = e.string("url") ?: "",
        fit = boxFitOf(e.string("fit")) ?: ContentScale.Crop,
        fitIsContain = e.string("fit")?.trim()?.lowercase() == "contain",
        alignment = peekAlignmentOf(e.string("alignment")) ?: RAlign.Center,
        placeholderColor = RfwArgs.color(e.args["placeholderColor"]),
        modifier = outer,
        contentModifier = if (drift) driftModifier() else Modifier,
    )
}

/** 用 DstIn 蒙版把边缘擦成透明：缓入曲线，过渡比线性渐变柔和，看不出分界 */
private fun Modifier.edgeFade(bottom: Float, left: Float, leftMin: Float): Modifier {
    if (bottom <= 0f && left <= 0f) return this
    return this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            if (bottom > 0f) {
                val s = 1f - bottom
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Black,
                        s to Color.Black,
                        (s + bottom * 0.35f) to Color.Black.copy(alpha = 0.78f),
                        (s + bottom * 0.70f) to Color.Black.copy(alpha = 0.32f),
                        1f to Color.Transparent,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
            if (left > 0f) {
                val floor = leftMin
                drawRect(
                    Brush.horizontalGradient(
                        0f to Color.Black.copy(alpha = floor),
                        (left * 0.45f) to Color.Black.copy(alpha = floor + (1f - floor) * 0.30f),
                        (left * 0.80f) to Color.Black.copy(alpha = floor + (1f - floor) * 0.78f),
                        left to Color.Black,
                        1f to Color.Black,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
        }
}

/** 16 秒一个来回、放大 6% 的慢推拉；只在绘制阶段读值，不触发重组 */
@Composable
private fun driftModifier(): Modifier {
    val transition = rememberInfiniteTransition(label = "drift")
    val scale = transition.animateFloat(
        1f, 1.06f,
        infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Reverse),
        label = "driftScale",
    )
    return Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

/**
 * _PeekT4Image：SizedBox.expand + CachedNetworkImage。
 * 占位色默认 surfaceContainerHigh；placeholderColor 为全透明、或 contain 且没给占位色时不画底色。
 * 加载完 140ms 淡入，失败显示 broken_image 图标，地址为空显示 movie 图标。
 */
@Composable
internal fun T4ImageView(
    rawUrl: String,
    fit: ContentScale,
    fitIsContain: Boolean,
    alignment: RAlign,
    placeholderColor: Color?,
    modifier: Modifier = Modifier,
    blurSigma: Float = 0f,
    sampleSizePx: Int? = null,
    contentModifier: Modifier = Modifier,
) {
    val host = LocalRfwPeekHost.current
    val transparent = placeholderColor == Color.Transparent || (placeholderColor == null && fitIsContain)
    val bg = if (transparent) null else (placeholderColor ?: host.placeholderColor)
    val url = rawUrl.trim()
    FConstrained(RBoxConstraints.tightFor(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY), modifier) {
        if (url.startsWith("rfwdemo:")) {
            DemoPoster(url.removePrefix("rfwdemo:").toIntOrNull() ?: 0)
            return@FConstrained
        }
        if (url.isEmpty() || url.startsWith("assets/")) {
            Box(Modifier.then(if (bg != null) Modifier.background(bg) else Modifier), contentAlignment = Alignment.Center) {
                if (bg != null) {
                    RfwIconGlyph(if (url.isEmpty()) 0xf1f5 else 0xeeff, "MaterialIcons", 24f, host.onSurfaceVariant)
                }
            }
            return@FConstrained
        }
        val request = rememberPicModelFade(url, sampleSizePx, crossfadeMs = 140)
        val painter = rememberAsyncImagePainter(request)
        val state by painter.state.collectAsState()
        val align = BiasAlignment(alignment.x, alignment.y)
        val blurMod = if (blurSigma > 0f && Build.VERSION.SDK_INT >= 31) {
            Modifier.blur(blurRadiusDpForSigma(blurSigma, LocalDensity.current.density).dp)
        } else Modifier
        Box(Modifier.then(if (bg != null) Modifier.background(bg) else Modifier)) {
            androidx.compose.foundation.Image(
                painter = painter,
                contentDescription = null,
                contentScale = fit,
                alignment = align,
                modifier = Modifier.fillMaxSize().then(contentModifier).then(blurMod),
            )
            if (state is AsyncImagePainter.State.Error && bg != null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    RfwIconGlyph(0xeeff, "MaterialIcons", 24f, host.onSurfaceVariant)
                }
            }
        }
    }
}

// ============================================================ PeekGlass

/**
 * _PeekGlass：ClipRRect + BackdropFilter(blur sigma) + 着色 + 1px 描边。
 * 背景模糊走 Haze（RenderEffect），sigma 换算成等效半径。
 */
@Composable
internal fun PeekGlass(e: RfwElement, modifier: Modifier) {
    val blur = (e.double("blur") ?: 18.0).toFloat()
    val radius = (e.double("radius") ?: 18.0).toFloat()
    val tint = RfwArgs.color(e.args["tintColor"]) ?: Color(0x55FFFFFF)
    val borderColor = RfwArgs.color(e.args["borderColor"]) ?: Color(0x66FFFFFF)
    val corners = RCorners.circular(radius)
    val shape = RfwRRectShape(corners)
    val host = LocalRfwPeekHost.current
    val density = LocalDensity.current.density
    val haze = host.hazeState
    var m = modifier.clip(shape)
    if (haze != null && blur > 0f) {
        m = m.hazeBlur(
            input = HazeInput.Backdrop(haze),
            style = HazeBlurStyle {
                blurRadius(blurRadiusDpForSigma(blur, density).dp)
                colorEffects(listOf(HazeColorEffect.tint(Color.Transparent)))
            },
        )
    }
    val decoration = RDecoration(color = tint, corners = corners, border = RBorder(RSide(borderColor, 1f), RSide(borderColor, 1f), RSide(borderColor, 1f), RSide(borderColor, 1f)))
    // DecoratedBox 不加 padding（和 Container 不同），子节点贴边
    FProxy(m.rfwDecoration(decoration), slot(e.child()))
}

// ============================================================ Immersive

@Composable
private fun animatedColor(target: Color) = animateColorAsState(target, tween(700, easing = EaseOutCubic), label = "immersive").value

private fun Modifier.verticalGradient(colors: List<Color>, stops: List<Float>): Modifier = drawBehind {
    drawRect(Brush.verticalGradient(*Array(colors.size) { stops[it] to colors[it] }))
}

@Composable
internal fun PeekImmersiveScaffold(e: RfwElement, modifier: Modifier) {
    val imageUrl = e.string("imageUrl") ?: ""
    val primary = animatedColor(RfwArgs.color(e.args["primaryColor"]) ?: Color(0xFF263238))
    val secondary = animatedColor(RfwArgs.color(e.args["secondaryColor"]) ?: Color(0xFF182126))
    val background = animatedColor(RfwArgs.color(e.args["backgroundColor"]) ?: Color(0xFF080C0F))
    FStack(
        RAlign.TopLeft, "expand", clip = true, positions = listOf(null, null, null), modifier = modifier,
        children = listOf(
            {
                if (imageUrl.isBlank()) FProxy(Modifier.background(background), null)
                else T4ImageView(imageUrl, ContentScale.Crop, false, RAlign.Center, null)
            },
            {
                FProxy(
                    Modifier.verticalGradient(
                        listOf(primary.copy(alpha = 0.18f), secondary.copy(alpha = 0.26f), background.copy(alpha = 0.68f), background.copy(alpha = 0.96f)),
                        listOf(0f, 0.36f, 0.70f, 1f),
                    ),
                    null,
                )
            },
            { RfwNode(e.child()) },
        ),
    )
}

@Composable
internal fun PeekImmersiveHero(e: RfwElement, modifier: Modifier) {
    val imageUrl = e.string("imageUrl") ?: ""
    val primary = animatedColor(RfwArgs.color(e.args["primaryColor"]) ?: Color(0xFF263238))
    val secondary = animatedColor(RfwArgs.color(e.args["secondaryColor"]) ?: Color(0xFF182126))
    val background = animatedColor(RfwArgs.color(e.args["backgroundColor"]) ?: Color(0xFF080C0F))
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp
    val baseFit = e.string("fit")
    val fitName = if (landscape) (e.string("landscapeFit")?.takeIf { boxFitOf(it) != null } ?: baseFit)
    else (e.string("portraitFit")?.takeIf { boxFitOf(it) != null } ?: baseFit)
    val fit = boxFitOf(fitName) ?: ContentScale.Fit
    val alignment = if (landscape) (peekAlignmentOf(e.string("landscapeAlignment")) ?: RAlign.Center)
    else (peekAlignmentOf(e.string("portraitAlignment")) ?: RAlign.TopCenter)
    val fitIsContain = (fitName ?: "contain").trim().lowercase() == "contain"
    FStack(
        RAlign.TopLeft, "expand", clip = true, positions = listOf(null, null, null, null), modifier = modifier,
        children = listOf(
            {
                FProxy(
                    Modifier.verticalGradient(
                        listOf(primary.copy(alpha = 0.14f), secondary.copy(alpha = 0.10f), background.copy(alpha = 0.04f)),
                        listOf(0f, 0.56f, 1f),
                    ),
                    null,
                )
            },
            {
                if (imageUrl.isBlank()) {
                    FProxy(Modifier.background(background), null)
                } else {
                    FStack(
                        RAlign.TopLeft, "expand", clip = true, positions = listOf(null, null),
                        children = listOf(
                            { T4ImageView(imageUrl, ContentScale.Crop, false, RAlign.Center, null, Modifier.alpha(0.98f)) },
                            { T4ImageView(imageUrl, fit, fitIsContain, alignment, null) },
                        ),
                    )
                }
            },
            {
                FProxy(
                    Modifier.verticalGradient(
                        listOf(Color.Transparent, secondary.copy(alpha = 0.04f), background.copy(alpha = 0.20f), background.copy(alpha = 0.06f)),
                        listOf(0f, 0.50f, 0.84f, 1f),
                    ),
                    null,
                )
            },
            { RfwNode(e.child()) },
        ),
    )
}

@Composable
internal fun PeekImmersiveBackdrop(e: RfwElement, modifier: Modifier) {
    val imageUrl = e.string("imageUrl") ?: ""
    val primary = animatedColor(RfwArgs.color(e.args["primaryColor"]) ?: Color(0xFF263238))
    val secondary = animatedColor(RfwArgs.color(e.args["secondaryColor"]) ?: Color(0xFF182126))
    val background = animatedColor(RfwArgs.color(e.args["backgroundColor"]) ?: Color(0xFF080C0F))
    FStack(
        RAlign.TopLeft, "expand", clip = true, positions = listOf(null, null, null), modifier = modifier,
        children = listOf(
            {
                FProxy(
                    Modifier.verticalGradient(
                        listOf(primary.copy(alpha = 0.94f), secondary.copy(alpha = 0.88f), background),
                        listOf(0f, 0.36f, 1f),
                    ),
                    null,
                )
            },
            {
                if (imageUrl.isBlank()) {
                    FProxy(Modifier.background(background), null)
                } else {
                    // ClipRect + ImageFiltered(blur 34) + Opacity 0.18；低版本没有 RenderEffect，用小图放大当模糊
                    val lowRes = if (Build.VERSION.SDK_INT >= 31) null else 48
                    T4ImageView(
                        imageUrl, ContentScale.Crop, false, RAlign.Center, null,
                        Modifier.alpha(0.18f),
                        blurSigma = 34f,
                        sampleSizePx = lowRes,
                    )
                }
            },
            {
                FProxy(
                    Modifier.verticalGradient(
                        listOf(primary.copy(alpha = 0.12f), secondary.copy(alpha = 0.22f), background.copy(alpha = 0.55f), background.copy(alpha = 0.96f)),
                        listOf(0f, 0.30f, 0.64f, 1f),
                    ),
                    null,
                )
            },
        ),
    )
}

// ============================================================ PeekCarousel

private const val VIRTUAL_BASE = 1_000_000

/**
 * _PeekHomeCarousel：无限循环 PageView（虚拟页从 1,000,000 对齐起步），
 * standard 样式页间 AnimatedPadding(水平 5，非当前页上下各 8)，
 * stack 样式在不可见的 PageView 上叠一层按 page 偏移计算的缩放/旋转/透明卡片。
 */
@Composable
internal fun PeekCarousel(e: RfwElement, modifier: Modifier) {
    val children = e.children()
    val count = children.size
    val autoPlay = e.bool("autoPlay") ?: true
    val style = e.string("style") ?: "standard"
    val showIndicators = e.bool("showIndicators") ?: true
    val indicatorAlignment = e.string("indicatorAlignment") ?: "end"
    val interval = (e.int("interval") ?: 4500).toLong()
    val fraction = (e.double("viewportFraction") ?: 0.94).toFloat().coerceIn(0.05f, 1f)
    val activeColor = RfwArgs.color(e.args["activeColor"]) ?: Color.White
    val inactiveColor = RfwArgs.color(e.args["inactiveColor"]) ?: Color(0x66FFFFFF)
    val stackScale = (e.double("stackScale") ?: 0.84).toFloat()
    val stackOpacity = (e.double("stackOpacity") ?: 0.56).toFloat()
    val stackOffset = (e.double("stackOffset") ?: 0.18).toFloat()
    val stackRotation = (e.double("stackRotation") ?: 0.025).toFloat()
    val syncPalette = e.bool("syncImmersivePalette") == true
    // 扩展：指示器离边距离（start/end 对齐时生效）和离底距离，默认与 PeekPro 一致
    val indicatorInset = (e.double("indicatorInset") ?: 24.0).toFloat()
    val indicatorBottom = (e.double("indicatorBottom") ?: 14.0).toFloat()
    val bleed = style == "bleed"
    val host = LocalRfwPeekHost.current
    val onImmersive = rememberUpdatedState(host.onImmersivePage)
    val onOpen = rememberUpdatedState(host.onOpenRecommend)

    if (count == 0) {
        FConstrained(RBoxConstraints.tightFor(0f, 0f), modifier, null)
        return
    }
    val virtual = count > 1
    val initial = if (virtual) VIRTUAL_BASE - (VIRTUAL_BASE % count) else 0
    val pager = rememberPagerState(initialPage = initial) { if (virtual) Int.MAX_VALUE else 1 }
    var index by remember { mutableIntStateOf(0) }
    fun actual(page: Int): Int = ((page % count) + count) % count

    LaunchedEffect(pager, count) {
        snapshotFlow { pager.currentPage }.collect { page ->
            val a = actual(page)
            if (a != index) {
                index = a
                if (syncPalette) onImmersive.value(a)
            }
        }
    }
    val static = LocalRfwStatic.current
    LaunchedEffect(autoPlay, interval, count, static) {
        if (!autoPlay || count < 2 || static) return@LaunchedEffect
        while (true) {
            delay(interval)
            if (!pager.isScrollInProgress) {
                pager.animateScrollToPage(pager.currentPage + 1, animationSpec = tween(420, easing = EaseOutCubic))
            }
        }
    }

    // 手动拖动后偶尔会停在两页之间（翻到一半时换取色触发重排、或纵向列表抢走手势让 fling 提前结束），
    // 静止时补一次吸附，保证一定整页对齐，不会在边上露出一条空缺
    LaunchedEffect(pager) {
        snapshotFlow { pager.isScrollInProgress }.collect { scrolling ->
            if (!scrolling && abs(pager.currentPageOffsetFraction) > 0.001f) {
                runCatching { pager.animateScrollToPage(pager.currentPage, animationSpec = tween(260, easing = EaseOutCubic)) }
            }
        }
    }

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    androidx.compose.foundation.layout.BoxWithConstraints(modifier, propagateMinConstraints = true) {
        val w = constraints.maxWidth.takeIf { it != INF } ?: 0
        val h = constraints.maxHeight.takeIf { it != INF } ?: 0
        val wDp = with(density) { w.toDp() }
        val pageDp = wDp * fraction
        val sidePad = (wDp - pageDp) / 2f
        Box(Modifier.viewportFillBox(w, h)) {
            if (style == "stack") {
                // 与 PeekPro 一致：可见卡片层只负责画（IgnorePointer），拖动交给透明的 PageView，点击按左/中/右三段处理。
                // 卡片层画在下面、PageView 叠在最上面：Compose 只把触摸交给最上层命中的兄弟节点，
                // 之前把点击层盖在 PageView 上面，拖动全被点击层吃掉，轮播就划不动了。
                StackVisuals(children, pager, count, w, h, stackScale, stackOpacity, stackOffset, stackRotation)
                HorizontalPager(
                    state = pager,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (static) Modifier else Modifier.pointerInput(count) {
                                // 不消费按下和移动：超过触摸阈值后 Pager 接管拖动，这里自动取消点击
                                detectTapGestures { pos ->
                                    val x = pos.x
                                    val current = pager.currentPage
                                    when {
                                        x < size.width * 0.18f -> scope.launch { pager.animateScrollToPage(current - 1, animationSpec = tween(420, easing = EaseOutCubic)) }
                                        x > size.width * 0.82f -> scope.launch { pager.animateScrollToPage(current + 1, animationSpec = tween(420, easing = EaseOutCubic)) }
                                        else -> onOpen.value(index)
                                    }
                                }
                            },
                        ),
                    userScrollEnabled = !static,
                    pageSize = PageSize.Fixed(pageDp),
                    contentPadding = PaddingValues(horizontal = sidePad),
                    beyondViewportPageCount = 0,
                    flingBehavior = rememberFlutterPageFling(pager),
                ) { Box(Modifier.fillMaxSize()) }
            } else {
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = !static,
                    pageSize = PageSize.Fixed(pageDp),
                    contentPadding = PaddingValues(horizontal = sidePad),
                    beyondViewportPageCount = 1,
                    flingBehavior = rememberFlutterPageFling(pager),
                ) { page ->
                    val a = actual(page)
                    if (bleed) {
                        // 通栏：页与页之间没有缝，翻页时当前页慢移 + 淡出、下一页叠上来，像镜头切换而不是卡片滑动
                        Layout(
                            content = { RfwNode(children[a]) },
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    // rel：这一页相对视口的位置，0 = 正中，-1 = 完全移到左边外，1 = 在右边外待命。
                                    // 只处理正在离开（rel < 0）的那页：反向补偿 70% 让它只走 30% 的距离并淡出，
                                    // 进来的一页正常滑入、压在上面。rel 到 -1 时透明度归零，静止时绝不会露出相邻页。
                                    val rel = ((page - pager.currentPage) - pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
                                    if (rel < 0f) {
                                        translationX = -rel * size.width * 0.7f
                                        alpha = 1f + rel
                                    } else {
                                        translationX = 0f
                                        alpha = 1f
                                    }
                                },
                        ) { ms, c ->
                            val pw = c.maxWidth
                            val ph = c.maxHeight
                            val p = ms.firstOrNull()?.measure(Constraints.fixed(pw, ph))
                            layout(pw, ph) { p?.place(0, 0) }
                        }
                    } else {
                        val vertical by animateDpAsState(if (a == index) 0.dp else 8.dp, tween(260, easing = LinearEasing), label = "carouselPad")
                        Layout(content = { RfwNode(children[a]) }, modifier = Modifier.fillMaxSize()) { ms, c ->
                            val pw = c.maxWidth
                            val ph = c.maxHeight
                            val hp = 5.dp.roundToPx()
                            val vp = vertical.roundToPx()
                            val p = ms.firstOrNull()?.measure(Constraints.fixed((pw - 2 * hp).coerceAtLeast(0), (ph - 2 * vp).coerceAtLeast(0)))
                            layout(pw, ph) { p?.place(hp, vp) }
                        }
                    }
                }
            }
            if (showIndicators && count > 1) {
                val bottom = indicatorBottom.dp
                Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = when (indicatorAlignment) {
                        "center" -> Alignment.BottomCenter
                        "start" -> Alignment.BottomStart
                        else -> Alignment.BottomEnd
                    },
                ) {
                    Box(
                        Modifier.padding(
                            start = if (indicatorAlignment == "start") indicatorInset.dp else 0.dp,
                            end = if (indicatorAlignment == "center" || indicatorAlignment == "start") 0.dp else indicatorInset.dp,
                            bottom = bottom,
                        ),
                    ) {
                        Indicators(count, index, activeColor, inactiveColor)
                    }
                }
            }
        }
    }
}

private fun Modifier.viewportFillBox(w: Int, h: Int): Modifier = this.then(
    Modifier.layout { m, _ ->
        val p = m.measure(Constraints.fixed(w, h))
        layout(w, h) { p.place(0, 0) }
    },
)

@Composable
private fun Indicators(count: Int, index: Int, active: Color, inactive: Color) {
    val visible = if (count <= 7) (0 until count).toList() else {
        var start = (index - 3).coerceIn(0, count - 7)
        if (start + 7 > count) start = count - 7
        (start until start + 7).toList()
    }
    androidx.compose.foundation.layout.Row {
        visible.forEach { i ->
            val selected = i == index
            val width by animateDpAsState(if (selected) 18.dp else 6.dp, tween(220, easing = LinearEasing), label = "dotW")
            val color by animateColorAsState(if (selected) active else inactive, tween(220, easing = LinearEasing), label = "dotC")
            Box(
                Modifier
                    .padding(horizontal = 3.dp)
                    .size(width, 6.dp)
                    .background(color, RoundedCornerShape(6.dp)),
            )
        }
    }
}

/** _buildStackVisuals：按距离从远到近绘制，近的压在上面 */
@Composable
private fun StackVisuals(
    children: List<RfwElement>,
    pager: androidx.compose.foundation.pager.PagerState,
    count: Int,
    w: Int,
    h: Int,
    stackScale: Float,
    stackOpacity: Float,
    stackOffset: Float,
    stackRotation: Float,
) {
    val page = pager.currentPage + pager.currentPageOffsetFraction
    val candidates = (floor(page).toInt() - 2..ceil(page).toInt() + 2).sortedWith(
        compareByDescending<Int> { abs(it - page) }.thenBy { it },
    )
    // 与 PeekPro 一致：按“由远到近”的顺序 putIfAbsent，同一张卡出现多次时保留最远的那个虚拟页
    val visibleMap = LinkedHashMap<Int, Int>()
    candidates.forEach { v ->
        val child = ((v % count) + count) % count
        visibleMap.putIfAbsent(child, v)
    }
    val visible = visibleMap.values.sortedWith(compareByDescending<Int> { abs(it - page) }.thenBy { it })
    val sideScale = stackScale.coerceIn(0.65f, 0.98f)
    val sideOpacity = stackOpacity.coerceIn(0.15f, 1f)
    val offsetFraction = stackOffset.coerceIn(0.08f, 0.32f)
    val rotation = stackRotation.coerceIn(0f, 0.10f)
    val density = LocalDensity.current.density
    CompositionLocalProvider(LocalRfwIgnorePointer provides true) {
        Box(Modifier.fillMaxSize()) {
            visible.forEach { v ->
                androidx.compose.runtime.key(v) {
                    val childIndex = ((v % count) + count) % count
                    val relative = v - page
                    val distance = abs(relative).coerceIn(0f, 2f)
                    val scale = (1f - (1f - sideScale) * distance).coerceIn(0.62f, 1f)
                    val opacity = (1f - (1f - sideOpacity) * distance).coerceIn(0.12f, 1f)
                    Layout(
                        content = { RfwNode(children[childIndex]) },
                        modifier = Modifier.graphicsLayer {
                            alpha = opacity
                            translationX = relative * w * offsetFraction
                            translationY = 14f * density * distance.coerceIn(0f, 1.5f)
                            rotationZ = (-relative * rotation) * (180f / Math.PI.toFloat())
                            scaleX = scale
                            scaleY = scale
                        },
                    ) { ms, _ ->
                        val p = ms.firstOrNull()?.measure(Constraints.fixed(w, h))
                        layout(w, h) { p?.place(0, 0) }
                    }
                }
            }
        }
    }
}


// ============================================================ core Image

/** core.widgets 的 Image：source 是网络地址或资源名；没给 fit 时 Flutter 用 scaleDown */
@Composable
internal fun RfwCoreImage(e: RfwElement, modifier: Modifier) {
    val source = e.string("source") ?: ""
    val w = e.double("width")?.toFloat()
    val h = e.double("height")?.toFloat()
    val fit = boxFitOf(e.string("fit")) ?: ContentScale.Inside
    val align = RfwArgs.alignment(e.args["alignment"]) ?: RAlign.Center
    FConstrained(RBoxConstraints.tightFor(w ?: Float.POSITIVE_INFINITY, h ?: Float.POSITIVE_INFINITY), modifier) {
        val request = rememberPicModelFade(source.takeIf { it.isNotBlank() }, crossfadeMs = 0)
        androidx.compose.foundation.Image(
            painter = rememberAsyncImagePainter(request),
            contentDescription = null,
            contentScale = fit,
            alignment = BiasAlignment(align.x, align.y),
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** 演示海报：按序号取色的电影感渐变 + 光斑，离线预览也有层次 */
@Composable
private fun DemoPoster(seed: Int) {
    val hue = (seed * 47f + 200f) % 360f
    val a = Color.hsl(hue, 0.55f, 0.42f)
    val b = Color.hsl((hue + 38f) % 360f, 0.62f, 0.18f)
    val glow = Color.hsl((hue + 300f) % 360f, 0.9f, 0.7f)
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(Brush.linearGradient(listOf(a, b), start = Offset.Zero, end = Offset(size.width, size.height)))
                drawCircle(
                    Brush.radialGradient(listOf(glow.copy(alpha = 0.55f), Color.Transparent), center = Offset(size.width * 0.72f, size.height * 0.28f), radius = size.minDimension * 0.7f),
                    radius = size.minDimension * 0.7f,
                    center = Offset(size.width * 0.72f, size.height * 0.28f),
                )
                drawRect(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.35f)))
            },
    )
}
