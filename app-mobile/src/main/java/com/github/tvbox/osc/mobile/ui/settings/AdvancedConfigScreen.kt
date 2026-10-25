package com.github.tvbox.osc.mobile.ui.settings

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.doubanreview.DoubanReviewService
import com.github.tvbox.osc.mobile.data.zhuiju.ZhuijuCalendarService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * 高级配置：三项远程服务地址（PeekPro 由后台下发，这里手动填）。
 * 视觉语言与设置页 SettingCard 一致：surfaceContainer 卡片 + 图标方块 + 统一输入框。
 */
@Composable
fun AdvancedConfigScreen(onBack: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var shellBase by rememberSaveable { mutableStateOf(ServiceConfig.danmakuShellBase) }
    var zhuijuBase by rememberSaveable { mutableStateOf(ServiceConfig.zhuijuBase) }
    var doubanBase by rememberSaveable { mutableStateOf(ServiceConfig.doubanReviewBase) }
    var testing by remember { mutableStateOf<String?>(null) }

    fun saveAll(showToast: Boolean = true): Boolean {
        // 简单校验：填了就得像地址
        val invalid = listOf(shellBase, zhuijuBase, doubanBase).any {
            it.isNotBlank() && !it.trim().startsWith("http://") && !it.trim().startsWith("https://")
        }
        if (invalid) {
            Toast.makeText(context, "服务地址要以 http:// 或 https:// 开头", Toast.LENGTH_SHORT).show()
            return false
        }
        ServiceConfig.danmakuShellBase = shellBase
        ServiceConfig.zhuijuBase = zhuijuBase
        ServiceConfig.doubanReviewBase = doubanBase
        if (showToast) Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
        return true
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
    ) {
        // AppBar
        Row(
            Modifier
                .fillMaxWidth()
                .height(52.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
            }
            Text("高级配置", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(
            "配置追更、剧评、壳子弹幕三项远程服务地址，留空表示关闭对应能力",
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 16.dp),
        )

        ServiceUrlCard(
            icon = Icons.Rounded.Subtitles,
            title = "壳子弹幕地址",
            subtitle = "远程服务地址",
            value = shellBase,
            onValueChange = { shellBase = it },
            testing = testing == "shell",
            onTest = {
                if (saveAll(showToast = false)) {
                    testing = "shell"
                    scope.launch {
                        val ok = pingService(ServiceConfig.danmakuShellBase, "/search?source=爱&key=test")
                        testing = null
                        Toast.makeText(context, if (ok) "壳子弹幕服务连接正常" else "壳子弹幕服务连接失败", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
        Spacer(Modifier.height(12.dp))
        ServiceUrlCard(
            icon = Icons.Rounded.CalendarMonth,
            title = "追更日历服务地址",
            subtitle = "剧集更新排期与追更周历（/search /calendar /health）",
            value = zhuijuBase,
            onValueChange = { zhuijuBase = it },
            testing = testing == "zhuiju",
            onTest = {
                if (saveAll(showToast = false)) {
                    testing = "zhuiju"
                    scope.launch {
                        val ok = ZhuijuCalendarService.ping()
                        testing = null
                        Toast.makeText(context, if (ok) "追更服务连接正常" else "追更服务连接失败", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
        Spacer(Modifier.height(12.dp))
        ServiceUrlCard(
            icon = Icons.Rounded.RateReview,
            title = "豆瓣剧评服务地址",
            subtitle = "豆瓣评分、短评与剧评（/subject /interests /reviews）",
            value = doubanBase,
            onValueChange = { doubanBase = it },
            testing = testing == "douban",
            onTest = {
                if (saveAll(showToast = false)) {
                    testing = "douban"
                    scope.launch {
                        val ok = DoubanReviewService.ping()
                        testing = null
                        Toast.makeText(context, if (ok) "剧评服务连接正常" else "剧评服务连接失败", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )

        Spacer(Modifier.height(24.dp))
        Button(
            onClick = { saveAll() },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp),
        ) { Text("保存", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
    }
}

/** 单个服务地址卡：图标方块 + 标题/说明 + 输入框 + 测试按钮（SettingCard 同款视觉） */
@Composable
private fun ServiceUrlCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    value: String,
    onValueChange: (String) -> Unit,
    testing: Boolean,
    onTest: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainer)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(scheme.primaryContainer.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, fontSize = 11.5.sp, lineHeight = 16.sp, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(12.dp))
        BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
        TextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodySmall.copy(color = scheme.onSurface),
            placeholder = { Text("http://", fontSize = 13.sp, color = scheme.onSurfaceVariant.copy(alpha = 0.6f)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = scheme.surfaceContainerHighest.copy(alpha = 0.5f),
                unfocusedContainerColor = scheme.surfaceContainerHighest.copy(alpha = 0.5f),
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        }
        // 测试按钮行（输入非空才可用）
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (testing) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("测试中…", fontSize = 12.sp, color = scheme.onSurfaceVariant)
            }
            IconButton(onClick = onTest, enabled = value.isNotBlank() && !testing, modifier = Modifier.size(36.dp)) {
                Text(
                    "测试",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = when {
                        testing || value.isBlank() -> scheme.onSurfaceVariant.copy(alpha = 0.4f)
                        else -> scheme.primary
                    },
                )
            }
        }
    }
}

/** 壳子弹幕没有 /health，直接探测一次搜索请求，HTTP 通即算可用 */
private suspend fun pingService(base: String, path: String): Boolean = withContext(Dispatchers.IO) {
    if (base.isBlank()) return@withContext false
    try {
        val url = "${base.trimEnd('/')}/$path"
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 5000
        connection.readTimeout = 5000
        connection.requestMethod = "GET"
        val ok = connection.responseCode in 200..499
        connection.disconnect()
        ok
    } catch (e: Exception) {
        false
    }
}
