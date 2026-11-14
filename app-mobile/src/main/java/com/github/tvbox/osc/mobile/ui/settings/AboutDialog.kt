package com.github.tvbox.osc.mobile.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay

private const val ProjectUrl = "https://github.com/ingriddaleusag-dotcom/Koreplay"
private const val SiteUrl = "https://ingriddaleusag-dotcom.github.io/Koreplay-site"

@Composable
internal fun AboutDialog(version: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val openLink: (String) -> Unit = { url ->
        runCatching { uriHandler.openUri(url) }.onFailure {
            Toast.makeText(context, "无法打开链接，请使用浏览器访问项目地址", Toast.LENGTH_SHORT).show()
        }
    }

    BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = scheme.surface,
            title = { Text("关于 Koreplay", color = scheme.onSurface) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        // 横屏屏高矮，弹窗正文按屏高收，按钮不被顶出
                        .heightIn(max = minOf(460.dp, com.github.tvbox.osc.mobile.ui.adaptive.adaptiveSheetHeight(0.62f, 0.5f)))
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    AboutSiteRow(SiteUrl, openLink)
                    AboutSection(
                        title = "版本 $version",
                        body = "面向 Android 手机与平板的原生媒体播放器\n© 2026 劈卡",
                    )
                    AboutLink("项目主页 · 源码与下载", ProjectUrl, openLink, detail = ProjectUrl)
                    AboutSection(
                        title = "开源协议",
                        body = "本项目采用 AGPL-3.0 开源协议。上游代码与第三方组件遵循各自许可，详见「版权与来源声明」。",
                    )
                    AboutSection(
                        title = "分发须知",
                        body = "保留版权与署名，按协议提供完整对应源码、标注修改并履行同许可义务。修改版提供远程网络交互时，须按协议向用户提供源码。请勿抹去作者署名、违规闭源分发或冒充官方。",
                    )
                    Column {
                        AboutLink("查看 AGPL-3.0 协议", "$ProjectUrl/blob/main/LICENSE", openLink)
                        AboutLink("版权与来源声明", "$ProjectUrl/blob/main/NOTICE", openLink)
                    }
                    AboutSection(
                        title = "使用提醒",
                        body = "本应用不提供影视内容或影视源。请合法使用内容，谨慎添加第三方接口与扩展，保护账号和隐私。软件按现状提供，详细说明见「免责声明」及协议全文。",
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = onDismiss) { Text("我知道了") }
            },
        )
    }
}

@Composable
private fun AboutSiteRow(url: String, onOpen: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = { onOpen(url) },
        shape = RoundedCornerShape(12.dp),
        color = scheme.primary.copy(alpha = 0.12f),
        contentColor = scheme.primary,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("官网主页", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    text = url,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.primary.copy(alpha = 0.8f),
                )
            }
        }
    }
}

@Composable
private fun AboutSection(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AboutLink(label: String, url: String, onOpen: (String) -> Unit, detail: String? = null) {
    TextButton(
        onClick = { onOpen(url) },
        modifier = Modifier.fillMaxWidth(),
        // 多行链接不能贴住默认胶囊按钮边缘，否则首尾行会被圆角裁掉。
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            if (detail != null) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
