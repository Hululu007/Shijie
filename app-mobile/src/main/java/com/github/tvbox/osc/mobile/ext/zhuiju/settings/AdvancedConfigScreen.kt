package com.github.tvbox.osc.mobile.ext.zhuiju.settings

import com.github.tvbox.osc.mobile.ui.settings.*
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ext.zhuiju.review.DoubanReviewService
import com.github.tvbox.osc.mobile.ext.zhuiju.data.ZhuijuCalendarService
import kotlinx.coroutines.launch

/**
 * 高级配置：追更、剧评两项远程服务地址（PeekPro 由后台下发，这里手动填）。
 * 壳子弹幕地址属于播放器，在设置 → 弹幕外观里填。视觉与设置页一致，组件来自 SettingsKit。
 */
@Composable
fun AdvancedConfigScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var zhuijuBase by rememberSaveable { mutableStateOf(ServiceConfig.zhuijuBase) }
    var doubanBase by rememberSaveable { mutableStateOf(ServiceConfig.doubanReviewBase) }
    var testing by remember { mutableStateOf<String?>(null) }

    fun saveAll(showToast: Boolean = true): Boolean {
        // 简单校验：填了就得像地址
        val invalid = listOf(zhuijuBase, doubanBase).any {
            it.isNotBlank() && !it.trim().startsWith("http://") && !it.trim().startsWith("https://")
        }
        if (invalid) {
            Toast.makeText(context, "服务地址要以 http:// 或 https:// 开头", Toast.LENGTH_SHORT).show()
            return false
        }
        ServiceConfig.zhuijuBase = zhuijuBase
        ServiceConfig.doubanReviewBase = doubanBase
        if (showToast) Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
        return true
    }

    SettingsPage(
        title = "高级配置",
        onBack = onBack,
        intro = "配置追更、剧评两项远程服务地址，留空表示关闭对应能力。壳子弹幕地址在「弹幕外观」里填写。",
        bottomBar = { SettingsPrimaryButton("保存", onClick = { saveAll() }) },
    ) {
        ServiceUrlGroup(
            title = "追更日历",
            icon = Icons.Rounded.CalendarMonth,
            iconColor = SettingsTint.Orange,
            name = "追更日历服务地址",
            hint = "剧集更新排期与追更周历（/search /calendar /health）",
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
        ServiceUrlGroup(
            title = "豆瓣剧评",
            icon = Icons.Rounded.RateReview,
            iconColor = SettingsTint.Green,
            name = "豆瓣剧评服务地址",
            hint = "豆瓣评分、短评与剧评（/subject /interests /reviews）",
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
    }
}

/** 单项服务：标题行（图标 + 名称 + 已配置状态）+ 输入框 + 测试连接 */
@Composable
private fun ServiceUrlGroup(
    title: String,
    icon: ImageVector,
    iconColor: Color,
    name: String,
    hint: String,
    value: String,
    onValueChange: (String) -> Unit,
    testing: Boolean,
    onTest: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    SettingsGroup(title) {
        SettingsRow(
            title = name,
            icon = icon,
            iconColor = iconColor,
            subtitle = hint,
            trailing = {
                if (value.isNotBlank()) SettingsBadge("已填写") else SettingsBadge("未配置", color = scheme.onSurfaceVariant)
            },
        )
        SettingsBlock(divider = false) {
            SettingsTextField(
                value = value,
                onValueChange = onValueChange,
                placeholder = "http://",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (testing) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = settingsAccent())
                    Spacer(Modifier.width(8.dp))
                    Text("测试中…", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                } else {
                    SettingsTopAction("测试连接", onClick = onTest, enabled = value.isNotBlank())
                }
            }
        }
    }
}
