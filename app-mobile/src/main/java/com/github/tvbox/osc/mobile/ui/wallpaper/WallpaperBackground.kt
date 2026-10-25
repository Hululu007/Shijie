package com.github.tvbox.osc.mobile.ui.wallpaper

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

/**
 * 壁纸背景容器（一比一移植 PeekPro WallpaperBackground Widget）：
 * 未启用 → 普通主题底色；启用且有效 → 壁纸层(不透明度/模糊) + 深色遮罩 + 内容层，
 * 内容层的 MaterialTheme 覆写为壁纸配色（文字/图标深浅随 textMode 切换，
 * 卡片容器透明 + 描边走 outlineVariant），对应 PeekPro getWallpaperTextColor 系列取色。
 *
 * [hazeState] 传入时壁纸层注册为 Haze 源，玻璃组件的磨砂能取到壁纸。
 */
@Composable
fun WallpaperBackground(
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    /**
     * 壁纸顶部下移量（详情页=状态栏+播放器高度）。>0 时壁纸分两段渲染：
     * 让位区（播放器+状态栏）照常透壁纸（cover 顶部对齐，状态栏后是壁纸最上层），
     * 内容区（播放器下方）把同一张壁纸以"只看内容区对应部分"重新起头铺——
     * 渐变/图片在内容区里显示完整（PeekPro 详情页：播放器下面能露完整壁纸）。
     */
    topOffset: androidx.compose.ui.unit.Dp = androidx.compose.ui.unit.Dp.Unspecified,
    content: @Composable BoxScope.() -> Unit,
) {
    val state by WallpaperStore.state.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme

    if (!state.isActive) {
        Box(modifier.background(scheme.background), content = content)
        return
    }

    // 有壁纸时状态栏/导航栏图标深浅随文字模式（PeekPro AnnotatedRegion overlayStyle）
    SystemBarIconClaim(lightIcons = state.useLightText)

    val offset = if (topOffset.value.isNaN()) 0.dp else topOffset
    Box(modifier) {
        // 加载中/图片缺失时的底色兜底（PeekPro frameBuilder 占位）
        Box(Modifier.matchParentSize().background(scheme.background))
        Box(
            Modifier
                .matchParentSize()
                .alpha(state.opacity)
                .then(if (hazeState != null) Modifier.hazeSource(hazeState) else Modifier),
        ) {
            if (offset > 0.dp) {
                // 上段：整页 cover——状态栏后面是壁纸最上层，播放器黑底压在其上
                Box(Modifier.fillMaxSize()) { WallpaperLayer(state) }
                // 下段：从播放器底缘起完整显示整张壁纸（Fit 不裁剪）
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight()
                        .padding(top = offset),
                ) {
                    WallpaperLayer(state, fit = ContentScale.Fit)
                }
            } else {
                WallpaperLayer(state)
            }
        }
        if (state.darkOverlay > 0f) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = state.darkOverlay)))
        }
        CompositionLocalProvider(
            LocalWallpaperBaseScheme provides scheme,
            LocalContentColor provides state.textColor(),
        ) {
            MaterialTheme(
                colorScheme = wallpaperScheme(
                    base = scheme,
                    text = state.textColor(),
                    secondary = state.secondaryTextColor(),
                    border = state.borderColor(),
                ),
            ) {
                content()
            }
        }
    }
}

/** 当前壁纸图层：渐变色 / 本地文件 / 网络缓存文件（无缓存时回退在线加载）。
 *  fit=ContentScale.Fit 时整张图完整显示（详情页内容区用），默认 Crop 铺满。 */
@Composable
private fun WallpaperLayer(state: WallpaperState, fit: ContentScale = ContentScale.Crop) {
    when (state.type) {
        WallpaperType.GRADIENT -> Box(
            Modifier.fillMaxSize().drawBehind { drawRect(state.gradientBrush(size)) },
        )
        WallpaperType.LOCAL -> WallpaperImage(
            path = state.localPath,
            blur = state.blur,
            fit = fit,
        )
        WallpaperType.NETWORK -> {
            val cached = state.cachedNetworkPath
            if (cached.isNotEmpty() && remember(cached) { java.io.File(cached).exists() }) {
                WallpaperImage(path = cached, blur = state.blur, fit = fit)
            } else {
                NetworkWallpaperImage(url = state.networkUrl, blur = state.blur, fit = fit)
            }
        }
    }
}

@Composable
private fun WallpaperImage(path: String, blur: Float, fit: ContentScale = ContentScale.Crop) {
    val context = LocalContext.current
    val model = remember(path, context) {
        ImageRequest.Builder(context).data(java.io.File(path)).crossfade(180).build()
    }
    val imageModifier = if (blur > 0f) Modifier.fillMaxSize().blur(blur.dp) else Modifier.fillMaxSize()
    AsyncImage(
        model = model,
        contentDescription = null,
        contentScale = fit,
        modifier = imageModifier,
    )
}

@Composable
private fun NetworkWallpaperImage(url: String, blur: Float, fit: ContentScale = ContentScale.Crop) {
    val context = LocalContext.current
    val model = remember(url, context) {
        val builder = ImageRequest.Builder(context).data(url).crossfade(180)
        val headers = WallpaperLibraryApi.getImageHeaders(url)
        builder.httpHeaders(
            NetworkHeaders.Builder().apply { headers.forEach { (k, v) -> set(k, v) } }.build(),
        )
        builder.build()
    }
    val imageModifier = if (blur > 0f) Modifier.fillMaxSize().blur(blur.dp) else Modifier.fillMaxSize()
    AsyncImage(
        model = model,
        contentDescription = null,
        contentScale = fit,
        modifier = imageModifier,
    )
}

/**
 * 壁纸主题覆写（PeekPro getSurfaceColor/getCardColor/getTextColor 的 Compose 等价物）：
 * 内容区 surface 全系透明（卡片浮在壁纸上，靠 outlineVariant 细描边分层，PeekPro
 * getCardDecoration 同款），文字/图标随深浅切换。弹窗/输入框等需要实底的组件用
 * [BaseThemeOverlay] 恢复原主题——PeekPro 的 Dialog 本就不吃壁纸配色。
 */
private fun wallpaperScheme(
    base: ColorScheme,
    text: Color,
    secondary: Color,
    border: Color,
): ColorScheme {
    // 关键：用 base 色 copy(alpha=0) 而不是 Color.Transparent——Transparent 的 RGB 是纯黑，
    // 业务代码里大量 surface.copy(alpha=0.9f) 会泄出半透明黑块；保留原 RGB 则浅色主题
    // 下自动呈白玻璃、深色主题黑玻璃（PeekPro 参考图的白玻璃信息卡同款观感）。
    return base.copy(
        background = base.background.copy(alpha = 0f),
        onBackground = text,
        onSurface = text,
        surfaceTint = Color.Transparent,
        surface = base.surface.copy(alpha = 0f),
        surfaceVariant = base.surfaceVariant.copy(alpha = 0f),
        surfaceContainerLow = base.surfaceContainerLow.copy(alpha = 0f),
        surfaceContainer = base.surfaceContainer.copy(alpha = 0f),
        surfaceContainerHigh = base.surfaceContainerHigh.copy(alpha = 0f),
        surfaceContainerHighest = base.surfaceContainerHighest.copy(alpha = 0f),
        onSurfaceVariant = secondary,
        outline = border,
        outlineVariant = border,
    )
}

/** 壁纸激活时保存的原主题（弹窗/输入框恢复实底用）；null=当前已在原主题 */
val LocalWallpaperBaseScheme = androidx.compose.runtime.staticCompositionLocalOf<ColorScheme?> { null }

/**
 * 恢复壁纸外的原主题：弹窗/输入框等需要实底可读的组件包这层（PeekPro 的 Dialog
 * 用 GetX 主题渲染、不吃壁纸配色，这是它的 Compose 等价物）。无壁纸时原样透传。
 */
@Composable
fun BaseThemeOverlay(content: @Composable () -> Unit) {
    val base = LocalWallpaperBaseScheme.current ?: run {
        content()
        return
    }
    CompositionLocalProvider(LocalWallpaperBaseScheme provides null) {
        MaterialTheme(colorScheme = base) {
            CompositionLocalProvider(LocalContentColor provides base.onSurface) {
                content()
            }
        }
    }
}

// ──────── 取色辅助（供显式打补丁的组件使用） ────────

/** 页面级底色：有壁纸时透明（PeekPro scaffold backgroundColor: hasWallpaper ? transparent : null） */
@Composable
fun wallpaperSurface(fallback: Color): Color {
    val state by WallpaperStore.state.collectAsStateWithLifecycle()
    return if (state.isActive) Color.Transparent else fallback
}

/** 卡片描边：有壁纸时按深浅切白/黑细边（PeekPro getCardDecoration），无壁纸时无边 */
@Composable
fun wallpaperCardBorder(): Color {
    val state by WallpaperStore.state.collectAsStateWithLifecycle()
    return if (state.isActive) state.cardBorderColor() else Color.Transparent
}
