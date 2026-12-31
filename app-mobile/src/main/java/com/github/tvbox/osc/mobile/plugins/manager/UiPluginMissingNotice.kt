package com.github.tvbox.osc.mobile.plugins.manager

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.plugins.PluginButton
import com.github.tvbox.osc.mobile.plugins.PluginButtonStyle
import com.github.tvbox.osc.mobile.plugins.PluginGlyph
import com.github.tvbox.osc.mobile.plugins.opaquePluginSurface
import com.github.tvbox.osc.mobile.plugins.pluginAmbientGlow
import com.github.tvbox.osc.mobile.ui.theme.themedShape

/**
 * 界面插件缺失或被拒时，把原因摊开说清，并给出唯一能自救的两个入口。
 *
 * 拒绝原因有两种来源：校验层自己写的中文（「此插件接口版本不受本体支持」等），和引擎抛上来的
 * 英文原文（截断包会抛 `zip END header not found`）。中文原样展示；英文套一层中文结论再把原文
 * 留在括号里——既让用户看懂该干什么，也不丢证据。
 */
internal fun uiPluginNoticeReason(failures: Map<String, String>): String {
    val raw = failures["ui"]?.trim().orEmpty()
    if (raw.isEmpty()) return "尚未安装界面插件"
    if (raw.any { it.code in 0x4E00..0x9FFF }) return raw
    return "界面插件加载失败（$raw）。请到插件市场重新下载安装"
}

/** 宿主兜底页专用（业务界面由 ui 插件提供，此时它还没加载）。 */
@Composable
internal fun UiPluginMissingNotice(
    reason: String,
    onOpenMarket: () -> Unit,
    onOpenManager: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.widthIn(max = 620.dp).fillMaxWidth(),
        shape = themedShape(22.dp),
        color = opaquePluginSurface(),
        shadowElevation = 14.dp,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().pluginAmbientGlow(colors.error, strength = 0.12f)) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    PluginGlyph(Icons.Rounded.Extension, colors.error, size = 40.dp, radius = 12.dp)
                    Column(
                        Modifier.weight(1f).padding(start = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text("界面插件未就绪", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = colors.onSurface)
                        Text(
                            reason,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = colors.error,
                        )
                    }
                }
                Text(
                    "业务界面由界面插件提供。到插件市场安装或更新与本体同版本的界面插件后，重开应用即可恢复。",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = colors.onSurfaceVariant,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PluginButton(
                        text = "插件管理",
                        onClick = onOpenManager,
                        modifier = Modifier.weight(1f),
                        style = PluginButtonStyle.Soft,
                        height = 38.dp,
                    )
                    PluginButton(
                        text = "前往插件市场",
                        onClick = onOpenMarket,
                        modifier = Modifier.weight(1.35f),
                        style = PluginButtonStyle.Primary,
                        icon = Icons.Rounded.Storefront,
                        height = 38.dp,
                    )
                }
            }
        }
    }
}
