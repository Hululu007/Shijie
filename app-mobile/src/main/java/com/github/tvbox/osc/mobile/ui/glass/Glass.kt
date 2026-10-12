package com.github.tvbox.osc.mobile.ui.glass

import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.ui.theme.GlassBase
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass

/**
 * 毛玻璃容器：只做高斯模糊，成本低，适合大面积背景。
 */
@Composable
fun GlassSurface(
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(24.dp),
    radius: Dp = 24.dp,
    tint: Color = GlassBase.copy(alpha = 0.55f),
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .clip(shape)
            .hazeBlur(
                input = HazeInput.Backdrop(hazeState),
                style = HazeBlurStyle {
                    blurRadius(radius)
                    colorEffects(listOf(HazeColorEffect.tint(tint)))
                },
                performanceMode = HazePerformanceMode.Default,
            ),
        content = content,
    )
}

/**
 * 液态玻璃：折射驱动，边缘会弯折背景、带高光与色散。
 *
 * 浅色底上的关键和深色不同：形状靠**边缘高光 + 投影**来定义，而不是靠底色深浅，
 * 所以 tint 用低透明度的白，specular 给足，色散要收敛（浅底上色散过强会显脏）。
 *
 * 底层是 RenderEffect 着色器，需要 API 31+；低版本 Haze 自行降级为普通模糊。
 * 成本明显高于 [GlassSurface]，同屏控制在 1-2 个。
 */
@Composable
fun LiquidGlass(
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(28.dp),
    tint: Color = GlassBase.copy(alpha = 0.28f),
    specularIntensity: Float = 0.85f,
    chromaticAberration: Float = 0.35f,
    interactionSource: InteractionSource? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val style = GlassStyle.regular.then {
        shape(shape)
        tint(tint)
        specularIntensity(specularIntensity)
        ambientResponse(0.6f)
        chromaticAberrationStrength(chromaticAberration)
    }
    Box(
        modifier = modifier
            .clip(shape)
            .hazeGlass(
                input = HazeInput.Backdrop(hazeState),
                style = style,
                performanceMode = HazePerformanceMode.Default,
                interactionSource = interactionSource,
            ),
        content = content,
    )
}
