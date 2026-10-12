package com.github.tvbox.osc.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.ui.glass.LiquidGlass
import com.github.tvbox.osc.mobile.ui.theme.Amber
import com.github.tvbox.osc.mobile.ui.theme.Canvas
import com.github.tvbox.osc.mobile.ui.theme.CanvasTop
import com.github.tvbox.osc.mobile.ui.theme.Surface
import com.github.tvbox.osc.mobile.ui.theme.SurfaceAlt
import com.github.tvbox.osc.mobile.ui.theme.TextPrimary
import com.github.tvbox.osc.mobile.ui.theme.TextSecondary
import com.github.tvbox.osc.mobile.ui.theme.TextTertiary
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

private enum class Tab(val label: String) {
    Home("首页"),
    Channel("频道"),
    Mine("我的"),
}

@Composable
fun MobileRoot() {
    val hazeState = rememberHazeState()
    var tab by remember { mutableStateOf(Tab.Home) }

    Box(Modifier.fillMaxSize()) {
        // 取源层：玻璃层从这里取像素
        Box(
            Modifier
                .fillMaxSize()
                .hazeSource(hazeState)
                .background(
                    Brush.verticalGradient(
                        listOf(CanvasTop, Canvas)
                    )
                )
        )

        Column(Modifier.fillMaxSize()) {
            TopBar()
            Box(Modifier.weight(1f)) {
                when (tab) {
                    Tab.Home -> HomePlaceholder()
                    Tab.Channel -> CenteredHint("频道页待实现")
                    Tab.Mine -> CenteredHint("我的页待实现")
                }
            }
            Spacer(Modifier.height(104.dp))
        }

        LiquidGlassNavBar(
            hazeState = hazeState,
            current = tab,
            onSelect = { tab = it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 20.dp, vertical = 28.dp),
        )
    }
}

@Composable
private fun TopBar() {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 56.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Koreplay",
            style = MaterialTheme.typography.headlineMedium,
            color = TextPrimary,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = "搜索",
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary,
        )
    }
}

@Composable
private fun HomePlaceholder() {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        // 占位主视觉
        Box(
            Modifier
                .fillMaxWidth()
                .height(200.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(
                    Brush.linearGradient(
                        listOf(SurfaceAlt, Surface)
                    )
                )
        )
        Spacer(Modifier.height(20.dp))
        Text(
            text = "继续观看",
            style = MaterialTheme.typography.titleLarge,
            color = TextPrimary,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(3) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(140.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Surface)
                )
            }
        }
    }
}

@Composable
private fun CenteredHint(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = TextTertiary)
    }
}

/**
 * 液态玻璃导航栏。整条栏是一个折射玻璃节点，
 * 按下时高光会跟着手指走（由 haze-glass 的 interaction 处理）。
 */
@Composable
private fun LiquidGlassNavBar(
    hazeState: HazeState,
    current: Tab,
    onSelect: (Tab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }

    LiquidGlass(
        hazeState = hazeState,
        shape = RoundedCornerShape(30.dp),
        modifier = modifier.fillMaxWidth(),
        interactionSource = interaction,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tab.entries.forEach { entry ->
                val selected = entry == current
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            if (selected) Amber.copy(alpha = 0.12f) else Color.Transparent
                        )
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                        ) { onSelect(entry) }
                        .padding(horizontal = 26.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = entry.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) Amber else TextTertiary,
                    )
                }
            }
        }
    }
}
