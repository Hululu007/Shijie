package com.github.tvbox.osc.mobile.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.ui.component.SectionCard
import com.github.tvbox.osc.mobile.ui.component.SectionTitle
import com.github.tvbox.osc.mobile.ui.component.SettingRow
import com.github.tvbox.osc.mobile.ui.theme.Amber
import com.github.tvbox.osc.mobile.ui.theme.PagePadding
import com.github.tvbox.osc.mobile.ui.theme.SpaceSm
import com.github.tvbox.osc.mobile.ui.theme.SpaceXxl
import com.github.tvbox.osc.mobile.ui.theme.TextPrimary
import com.github.tvbox.osc.mobile.ui.theme.TextTertiary
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.HistoryHelper
import com.orhanobut.hawk.Hawk

@Composable
fun SettingsScreen(
    apiUrl: String,
    sourceName: String,
    siteCount: Int,
    onEditApi: () -> Unit,
    onAbout: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        // 页面标题
        Column(Modifier.padding(start = PagePadding, end = PagePadding, top = 56.dp, bottom = SpaceXxl)) {
            Text("设置", style = MaterialTheme.typography.displaySmall, color = TextPrimary)
            Spacer(Modifier.height(SpaceSm))
            Text(
                text = if (siteCount > 0) "当前数据源 $sourceName · $siteCount 个站点" else "尚未加载数据源",
                style = MaterialTheme.typography.bodyMedium,
                color = TextTertiary,
            )
        }

        SectionTitle("数据源")
        SectionCard {
            SettingRow(
                icon = Icons.Rounded.Storage,
                title = "接口配置",
                value = apiDisplayName(apiUrl),
                tint = Amber,
                showDivider = false,
                onClick = onEditApi,
            )
        }

        Spacer(Modifier.height(SpaceXxl))

        SectionTitle("其他")
        SectionCard {
            SettingRow(
                icon = Icons.Rounded.Info,
                title = "关于 Koreplay",
                tint = TextTertiary,
                showDivider = false,
                onClick = onAbout,
            )
        }

        Spacer(Modifier.height(120.dp))
    }
}
/** 优先显示用户起的名字，没起名字就显示地址 */
private fun apiDisplayName(apiUrl: String): String {
    if (apiUrl.isBlank()) return "未设置"
    val named = Hawk.get(HawkConfig.API_LINE_LIST, ArrayList<String>())
        .firstOrNull { HistoryHelper.getApiLineUrl(it) == apiUrl }
        ?.let { HistoryHelper.getApiLineName(it) }
    return named?.takeIf { it.isNotBlank() && it != apiUrl } ?: apiUrl
}