package com.github.tvbox.osc.mobile.ui.tmdb

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Source
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbAutoScraper
import com.github.tvbox.osc.mobile.tmdb.TmdbStore

/**
 * TMDB 配置页，一比一复刻 PeekPro TmdbConfigView：
 * 功能开关 → 站源匹配管理 → Access Token → 代理设置 → 底部按钮。
 */
@Composable
fun TmdbConfigScreen(
    onBack: () -> Unit,
    onOpenSourceMatch: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val sources = remember { ApiConfig.get().getSourceBeanList() }

    var accessToken by rememberSaveable {
        mutableStateOf(TmdbStore.accessToken.ifEmpty { TmdbStore.DEFAULT_ACCESS_TOKEN })
    }
    var apiProxy by rememberSaveable { mutableStateOf(TmdbStore.apiProxy) }
    var imageProxy by rememberSaveable { mutableStateOf(TmdbStore.imageProxy) }
    var tokenVisible by rememberSaveable { mutableStateOf(false) }
    var integration by rememberSaveable { mutableStateOf(TmdbStore.integrationEnabled) }
    var inlinePlay by rememberSaveable { mutableStateOf(TmdbStore.inlinePlaybackEnabled) }
    var style2 by rememberSaveable { mutableStateOf(TmdbStore.style2Enabled) }
    var autoScrape by rememberSaveable { mutableStateOf(TmdbStore.autoScrapeEnabled) }
    // 打开集成时自动纠正依赖关系（PeekPro onInit 同款）
    if (!integration && inlinePlay) inlinePlay = false

    val matchCount = remember(integration) { TmdbStore.sourceMatchEnabledCount(sources.map { it.key }) }

    Column(
        Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState()),
    ) {
        // AppBar
        Row(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(start = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
            }
            Text("TMDB 配置", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }

        // 功能开关
        Surface(
            color = scheme.surfaceContainer,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 16.dp),
        ) {
            Column {
                ConfigCardHeader(icon = Icons.Rounded.Tune, title = "功能开关")
                SwitchRow(
                    title = "启用 TMDB 集成",
                    subtitle = "开启后视频详情页将显示 TMDB 剧情等信息",
                    checked = integration,
                    onCheckedChange = { value ->
                        integration = value
                        if (!value) inlinePlay = false
                    },
                )
                SwitchRow(
                    title = "TMDB 详情页内联播放",
                    subtitle = if (integration) "开启后会在 TMDB 详情页内直接预加载视频详情，并在当前页面播放和选集"
                    else "仅在启用 TMDB 集成后可用，TMDB 关闭时此功能会自动关闭",
                    subtitleAlpha = if (integration) 1f else 0.75f,
                    checked = integration && inlinePlay,
                    enabled = integration,
                    onCheckedChange = { value -> inlinePlay = value },
                )
                SwitchRow(
                    title = "TMDB 详情页样式二",
                    subtitle = "开启后 TMDB 详情页会切换到新的沉浸式布局（横竖屏均生效）",
                    checked = style2,
                    onCheckedChange = { style2 = it },
                )
                SwitchRow(
                    title = "自动刮削",
                    subtitle = if (integration) "开启后列表数据加载完会后台自动匹配 TMDB，匹配成功的点开直接进 TMDB 详情页"
                    else "仅在启用 TMDB 集成后可用",
                    subtitleAlpha = if (integration) 1f else 0.75f,
                    checked = autoScrape,
                    enabled = integration,
                    onCheckedChange = { value ->
                        autoScrape = value
                        if (!value) {
                            TmdbAutoScraper.stop()
                        } else {
                            TmdbAutoScraper.reset()
                        }
                    },
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // 站源匹配管理
        Surface(
            color = scheme.surfaceContainer,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onOpenSourceMatch)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(scheme.primaryContainer.copy(alpha = 0.5f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Source, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text("站源匹配管理", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "已启用 $matchCount / ${sources.size} 个站源",
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                    )
                }
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = scheme.onSurfaceVariant.copy(alpha = 0.5f), modifier = Modifier.size(16.dp))
            }
        }

        Spacer(Modifier.height(8.dp))

        // Access Token
        Surface(
            color = scheme.surfaceContainer,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Column {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 12.dp, top = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(scheme.primaryContainer.copy(alpha = 0.5f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Key, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(16.dp))
                    Text("Access Token", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    TextButtonLike(
                        label = "获取",
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.themoviedb.org/settings/api")))
                            }
                        },
                    )
                }
                BaseThemeOverlay {
                val scheme = MaterialTheme.colorScheme
                TextField(
                    value = accessToken,
                    onValueChange = { accessToken = it },
                    singleLine = !tokenVisible,
                    visualTransformation = if (tokenVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    textStyle = MaterialTheme.typography.bodySmall,
                    placeholder = { Text("以 eyJ 开头的长字符串", fontSize = 14.sp, color = scheme.onSurfaceVariant.copy(alpha = 0.6f)) },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = scheme.surfaceContainerHighest.copy(alpha = 0.5f),
                        unfocusedContainerColor = scheme.surfaceContainerHighest.copy(alpha = 0.5f),
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    trailingIcon = {
                        IconButton(onClick = { tokenVisible = !tokenVisible }) {
                            Icon(
                                if (tokenVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (tokenVisible) "隐藏 Token" else "显示 Token",
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // 代理设置
        Surface(
            color = scheme.surfaceContainer,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Column(Modifier.padding(bottom = 16.dp)) {
                Row(Modifier.padding(start = 16.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(scheme.primaryContainer.copy(alpha = 0.5f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Dns, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text("代理设置", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "国内用户需设置代理才能访问 TMDB，留空则使用官方地址",
                            fontSize = 12.sp,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                ProxyInput(
                    label = "API 代理",
                    hint = "https://api.tmdb.org",
                    value = apiProxy,
                    onValueChange = { apiProxy = it },
                    proxies = TmdbStore.recommendedApiProxies,
                )
                Spacer(Modifier.height(12.dp))
                ProxyInput(
                    label = "图片代理",
                    hint = "https://images.tmdb.org/t/p",
                    value = imageProxy,
                    onValueChange = { imageProxy = it },
                    proxies = TmdbStore.recommendedImageProxies,
                )
            }
        }

        // 底部按钮
        Row(
            Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(
                onClick = {
                    TmdbStore.clearConfig()
                    accessToken = ""
                    apiProxy = ""
                    imageProxy = ""
                    Toast.makeText(context, "配置已清除", Toast.LENGTH_SHORT).show()
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp),
            ) { Text("清除配置") }
            Button(
                onClick = {
                    val token = accessToken.trim()
                    if (token.isEmpty()) {
                        Toast.makeText(context, "请填写 Access Token", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    TmdbStore.accessToken = token
                    TmdbStore.apiProxy = apiProxy.trim()
                    TmdbStore.imageProxy = imageProxy.trim()
                    TmdbStore.integrationEnabled = integration
                    TmdbStore.inlinePlaybackEnabled = integration && inlinePlay
                    TmdbStore.style2Enabled = style2
                    TmdbStore.autoScrapeEnabled = autoScrape
                    TmdbAutoScraper.reset()
                    Toast.makeText(context, "配置已保存", Toast.LENGTH_SHORT).show()
                    onBack()
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(2f)
                    .height(46.dp),
            ) { Text("保存配置") }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** 卡片头：图标方块 + 标题（设置页 SettingCard 同款视觉） */
@Composable
private fun ConfigCardHeader(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.primaryContainer.copy(alpha = 0.5f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(16.dp))
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    subtitleAlpha: Float = 1f,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.6f))
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                color = scheme.onSurfaceVariant.copy(alpha = subtitleAlpha.coerceAtMost(1f)),
            )
        }
        Switch(checked = checked, onCheckedChange = { if (enabled) onCheckedChange(it) }, enabled = enabled)
    }
}

@Composable
private fun ProxyInput(
    label: String,
    hint: String,
    value: String,
    onValueChange: (String) -> Unit,
    proxies: List<Pair<String, String>>,
) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
        TextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            placeholder = { Text(hint, fontSize = 14.sp, color = scheme.onSurfaceVariant.copy(alpha = 0.6f)) },
            colors = TextFieldDefaults.colors(
                focusedContainerColor = scheme.surfaceContainerHighest.copy(alpha = 0.5f),
                unfocusedContainerColor = scheme.surfaceContainerHighest.copy(alpha = 0.5f),
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            shape = RoundedCornerShape(12.dp),
            trailingIcon = {
                if (value.isNotEmpty()) {
                    IconButton(onClick = { onValueChange("") }) {
                        Icon(Icons.Rounded.Clear, contentDescription = "清空", modifier = Modifier.size(18.dp))
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            proxies.forEach { (name, _) ->
                Surface(
                    color = scheme.secondaryContainer.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable {
                        // 点击推荐 chip 直接填官方/代理地址
                        val url = proxies.firstOrNull { it.first == name }?.second.orEmpty()
                        if (url.isNotEmpty()) onValueChange(url)
                    },
                ) {
                    Text(
                        name,
                        fontSize = 12.sp,
                        color = scheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TextButtonLike(label: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp), tint = scheme.primary)
        Spacer(Modifier.width(4.dp))
        Text(label, color = scheme.primary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
