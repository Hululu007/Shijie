package com.github.tvbox.osc.mobile.ui.tmdb

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel

/**
 * TMDB 详情页的悬浮磨砂玻璃面板：无遮罩、竖屏 50% / 横屏 66% 高、圆角 28 白玻璃浮在页面上，点外部关闭。
 */
@Composable
fun TmdbGlassPanelSheet(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val config = LocalConfiguration.current
    val landscape = config.screenWidthDp > config.screenHeightDp
    val sheetHeight = config.screenHeightDp.dp * if (landscape) 0.66f else 0.5f
    val panelShape = RoundedCornerShape(28.dp)

    Box(
        Modifier
            .fillMaxSize()
            .clickable(onClick = onDismiss),
    ) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                .fillMaxWidth()
                .height(sheetHeight)
                .shadow(elevation = 20.dp, shape = panelShape, ambientColor = Color.Black.copy(alpha = 0.16f), spotColor = Color.Black.copy(alpha = 0.16f))
                .clip(panelShape)
                // 实底深色玻璃（与剧情侧板 0xFF16181D 一致）：磨砂白玻璃在亮图上会看不清字
                .background(Color(0xF214181D))
                .border(1.dp, Color.White.copy(alpha = 0.14f), panelShape)
                // 面板空白处的点击不落到遮罩上
                .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {},
        ) {
            content()
        }
    }
}

internal data class PortraitSheetArtwork(val url: String = "", val tint: Color = Color(0xFF38434E))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TmdbStyle2Sheet(
    title: String,
    artwork: PortraitSheetArtwork,
    onDismiss: () -> Unit,
    frosted: Boolean = true,
    content: @Composable () -> Unit,
) {
    val config = LocalConfiguration.current
    val landscape = config.screenWidthDp > config.screenHeightDp
    val panelHeight = config.screenHeightDp.dp * if (landscape) .86f else .66f
    val shape = RoundedCornerShape(26.dp)
    val scheme = tmdbGlassColors(artwork.tint)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        dragHandle = null,
        shape = shape,
        containerColor = Color.Transparent,
        scrimColor = Color.Black.copy(alpha = .38f),
        sheetMaxWidth = if (landscape) 720.dp else 640.dp,
        contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom) },
    ) {
        Box(
            Modifier.fillMaxWidth().height(panelHeight)
                .padding(start = 10.dp, end = 10.dp, bottom = 8.dp)
                .clip(shape).testTag("tmdbStyle2Panel"),
        ) {
            TmdbFrostedBackdrop(artwork, shape, frosted)
            MaterialTheme(colorScheme = scheme) {
                Column(Modifier.fillMaxWidth().fillMaxHeight()) {
                    Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp)
                        .size(32.dp, 3.dp).background(scheme.outlineVariant, CircleShape))
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(title, Modifier.weight(1f).testTag("tmdbStyle2PanelTitle"), color = scheme.onSurface,
                            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IconButton(onClick = onDismiss) {
                            Box(Modifier.size(30.dp).background(scheme.surfaceContainer, CircleShape), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Close, "关闭", Modifier.size(18.dp), tint = scheme.onSurface)
                            }
                        }
                    }
                    HorizontalDivider(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), color = scheme.outlineVariant, thickness = .5.dp)
                    Box(Modifier.fillMaxWidth().weight(1f)) { content() }
                }
            }
        }
    }
}

@Composable
internal fun tmdbGlassColors(tint: Color) =
    remember(tint) {
        val accent = lerp(tint, Color.White, .82f)
        darkColorScheme(
            primary = accent, onPrimary = Color(0xFF182029),
            primaryContainer = lerp(tint, Color(0xFF455362), .72f), onPrimaryContainer = Color.White,
            secondaryContainer = Color(0xFF38424B), onSecondaryContainer = Color.White,
            background = Color.Transparent, surface = Color.Transparent,
            surfaceContainerLow = Color.White.copy(alpha = .06f), surfaceContainer = Color.White.copy(alpha = .09f),
            surfaceContainerHighest = Color.White.copy(alpha = .16f),
            onSurface = Color.White, onSurfaceVariant = Color(0xFFE0E4E9),
            outline = Color(0xFFBEC6D0), outlineVariant = Color.White.copy(alpha = .22f),
        )
    }

@Composable
internal fun BoxScope.TmdbFrostedBackdrop(artwork: PortraitSheetArtwork, shape: Shape, frosted: Boolean = true) {
    if (frosted) {
        Box(Modifier.matchParentSize().background(artwork.tint))
        // Only the artwork layer is blurred. Recording the underlying WebView can drop tiles.
        if (android.os.Build.VERSION.SDK_INT >= 31 && artwork.url.isNotEmpty()) {
            AsyncImage(
                model = rememberPicModel(artwork.url, sizePx = 128), contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize().blur(30.dp),
            )
        }
    }
    val ink = Color(0xFF101419)
    Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
        ink.copy(alpha = if (frosted) .76f else .66f), ink.copy(alpha = if (frosted) .92f else .81f),
    ))).border(1.dp, Color.White.copy(alpha = .18f), shape))
}
