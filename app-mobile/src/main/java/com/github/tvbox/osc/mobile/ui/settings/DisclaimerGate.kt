package com.github.tvbox.osc.mobile.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import com.github.tvbox.osc.mobile.ui.adaptive.windowLayout

/**
 * 首次启动的条款页：不同意直接退出，返回键不生效。
 * 竖屏上下排（标题 → 条款滚动 → 按钮）；横屏左右排：左侧标题和两个按钮常驻，右侧条款滚动，
 * 手机横放时按钮不会被挤出屏幕，平板/折叠屏上正文也不会拉成一整排长行。
 */
@Composable
fun DisclaimerGate(onAccept: () -> Unit, onDecline: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val layout = windowLayout()
    BackHandler { }

    Box(
        Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .horizontalSafePadding(),
    ) {
        if (layout.landscape) {
            Row(
                Modifier
                    .readableWidth(960.dp)
                    .fillMaxHeight()
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                Column(Modifier.weight(0.38f).fillMaxHeight()) {
                    DisclaimerHeader()
                    Spacer(Modifier.weight(1f))
                    // 横屏左栏按钮上下叠放，主操作在上
                    Button(onClick = onAccept, modifier = Modifier.fillMaxWidth()) {
                        Text("同意并继续")
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = onDecline, modifier = Modifier.fillMaxWidth()) {
                        Text("不同意")
                    }
                }
                Column(Modifier.weight(0.62f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                    DisclaimerClauses()
                }
            }
        } else {
            Column(
                Modifier
                    .readableWidth()
                    .fillMaxHeight()
                    .padding(horizontal = 24.dp, vertical = 20.dp),
            ) {
                DisclaimerHeader()
                Spacer(Modifier.height(16.dp))
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                ) {
                    DisclaimerClauses()
                }
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onDecline, modifier = Modifier.weight(1f)) {
                        Text("不同意")
                    }
                    Spacer(Modifier.width(12.dp))
                    Button(onClick = onAccept, modifier = Modifier.weight(1f)) {
                        Text("同意并继续")
                    }
                }
            }
        }
    }
}

@Composable
private fun DisclaimerHeader() {
    val scheme = MaterialTheme.colorScheme
    Text(
        text = Disclaimer.TITLE,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        color = scheme.onBackground,
    )
    Spacer(Modifier.height(6.dp))
    Text(
        text = Disclaimer.LEAD,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        color = scheme.primary,
    )
}

@Composable
private fun ColumnScope.DisclaimerClauses() {
    val scheme = MaterialTheme.colorScheme
    Disclaimer.clauses.forEachIndexed { index, (head, body) ->
        Text(
            text = "${index + 1}. $head",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onBackground,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = body,
            fontSize = 12.5.sp,
            lineHeight = 19.sp,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
    }
    Text(
        text = Disclaimer.FOOTER,
        fontSize = 12.sp,
        color = scheme.onSurfaceVariant,
    )
}
