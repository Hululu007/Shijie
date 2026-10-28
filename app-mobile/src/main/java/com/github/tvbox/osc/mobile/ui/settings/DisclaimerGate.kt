package com.github.tvbox.osc.mobile.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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

/** 首次启动的条款页：不同意直接退出，返回键不生效 */
@Composable
fun DisclaimerGate(onAccept: () -> Unit, onDecline: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    BackHandler { }

    Column(
        Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
    ) {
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
        Spacer(Modifier.height(16.dp))
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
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
