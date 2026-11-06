package com.github.tvbox.osc.mobile.ui.tmdb

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp

/**
 * TMDB 详情页的悬浮磨砂玻璃面板壳（PeekPro _showZhuijuPanel 的 showModalBottomSheet：
 * 无遮罩、竖屏 50% / 横屏 66% 高、圆角 28 白玻璃浮在页面上，点外部关闭）。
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
