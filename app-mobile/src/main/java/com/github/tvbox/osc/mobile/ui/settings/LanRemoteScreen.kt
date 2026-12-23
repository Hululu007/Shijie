package com.github.tvbox.osc.mobile.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.server.ControlManager
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk

/**
 * 局域网遥控：本机服务（9978/9979）默认只绑 127.0.0.1，局域网连不上。
 * 打开后绑全部网卡，但搜索 / 推送 / 改接口 / 上传文件这些接口都要求 6 位配对码。
 */
@Composable
fun LanRemoteScreen(onBack: () -> Unit) {
    var enabled by remember { mutableStateOf(Hawk.get(HawkConfig.LAN_REMOTE_ENABLED, false) == true) }
    var code by remember { mutableStateOf(ControlManager.get().pairingCode) }
    var lanAddress by remember { mutableStateOf(ControlManager.get().lanAddress) }
    var localAddress by remember { mutableStateOf(ControlManager.get().localAddress) }

    fun refresh() {
        code = ControlManager.get().pairingCode
        lanAddress = ControlManager.get().lanAddress
        localAddress = ControlManager.get().localAddress
    }

    SettingsPage(
        title = "局域网遥控",
        onBack = onBack,
        intro = "用手机浏览器遥控这台设备：搜索、推送播放地址、换接口、传文件。默认只在设备本机能访问，" +
            "打开局域网开关后同一 Wi-Fi 下的设备才连得上，而且必须先输入 6 位配对码。",
    ) {
        SettingsGroup(footer = if (enabled) {
            "配对码只在设备本机显示，浏览器配对成功后凭 cookie 免密 7 天；换配对码会立刻把已配对的设备踢下线。不用遥控时建议把这个开关关掉。"
        } else {
            "关闭时服务只监听 127.0.0.1，局域网里的其它设备连端口都握不上手，页面、搜索、上传全部不可达。"
        }) {
            SettingsSwitchRow(
                title = "允许局域网访问",
                icon = Icons.Rounded.Wifi,
                iconColor = SettingsTint.Green,
                subtitle = if (enabled) "已开启：局域网需配对码" else "已关闭：仅本机可访问",
                checked = enabled,
                divider = false,
                onCheckedChange = { on ->
                    enabled = on
                    Hawk.put(HawkConfig.LAN_REMOTE_ENABLED, on)
                    ControlManager.get().restart()
                    refresh()
                },
            )
        }

        SettingsGroup(title = "配对码", action = "换一个", onAction = {
            ControlManager.get().refreshPairingCode()
            refresh()
        }) {
            SettingsBlock(divider = false) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp)) {
                    Text(
                        code,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 8.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (enabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (enabled) "在浏览器弹出的配对框里输入这 6 位数字" else "开关打开后，用这 6 位数字在浏览器里配对",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        SettingsGroup(title = "访问地址", footer = "把局域网地址填到手机浏览器里就能打开遥控页；本机地址是设备自己（内置浏览器 / clan://）用的。") {
            SettingsRow(
                title = "本机地址",
                subtitle = localAddress.ifEmpty { "服务未启动" },
                divider = true,
            )
            SettingsRow(
                title = "局域网地址",
                subtitle = if (enabled) lanAddress.ifEmpty { "读取中…" } else "未开启局域网访问",
                divider = false,
            )
        }
    }
}
