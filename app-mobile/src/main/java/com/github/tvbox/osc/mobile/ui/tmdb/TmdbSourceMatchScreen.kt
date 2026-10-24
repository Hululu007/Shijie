package com.github.tvbox.osc.mobile.ui.tmdb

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Source
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.mobile.tmdb.TmdbStore

private data class SourceRow(val key: String, val name: String)

/**
 * 站源 TMDB 匹配管理，一比一复刻 PeekPro TmdbSourceMatchSettingsView：
 * 搜索 + 统计 + 站源卡片（主开关 + 匹配失败提示子项）+ 批量菜单。
 */
@Composable
fun TmdbSourceMatchScreen(onBack: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val allSources = remember { ApiConfig.get().getSourceBeanList().map { SourceRow(it.key, it.name) } }

    var query by remember { mutableStateOf("") }
    // 版本号驱动重算（批量操作后刷新）
    var revision by remember { mutableStateOf(0) }

    val filtered = remember(query, allSources) {
        if (query.isEmpty()) allSources
        else allSources.filter { it.name.lowercase().contains(query.lowercase()) }
    }
    val enabledCount = remember(allSources, revision) { TmdbStore.sourceMatchEnabledCount(allSources.map { it.key }) }

    Column(
        Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding(),
    ) {
        // AppBar + 批量菜单
        Row(
            Modifier
                .fillMaxWidth()
                .height(52.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
            }
            Text("站源 TMDB 匹配", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            var menuOpen by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "批量操作")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("全部启用匹配", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = scheme.primary) },
                        enabled = false,
                        onClick = {},
                    )
                    DropdownMenuItem(
                        text = { Text("启用全部") },
                        leadingIcon = { Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp)) },
                        onClick = {
                            allSources.forEach { TmdbStore.setSourceMatch(it.key, true) }
                            revision++; menuOpen = false
                            Toast.makeText(context, "已全部启用 TMDB 匹配", Toast.LENGTH_SHORT).show()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("禁用全部") },
                        leadingIcon = { Icon(Icons.Rounded.Cancel, null, Modifier.size(18.dp)) },
                        onClick = {
                            allSources.forEach { TmdbStore.setSourceMatch(it.key, false) }
                            revision++; menuOpen = false
                            Toast.makeText(context, "已全部禁用 TMDB 匹配", Toast.LENGTH_SHORT).show()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("匹配失败提示", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = scheme.primary) },
                        enabled = false,
                        onClick = {},
                    )
                    DropdownMenuItem(
                        text = { Text("启用全部") },
                        leadingIcon = { Icon(Icons.Rounded.NotificationsActive, null, Modifier.size(18.dp)) },
                        onClick = {
                            allSources.forEach { TmdbStore.setSourceMatchPrompt(it.key, true) }
                            revision++; menuOpen = false
                            Toast.makeText(context, "已全部启用匹配失败提示", Toast.LENGTH_SHORT).show()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("禁用全部") },
                        leadingIcon = { Icon(Icons.Rounded.NotificationsOff, null, Modifier.size(18.dp)) },
                        onClick = {
                            allSources.forEach { TmdbStore.setSourceMatchPrompt(it.key, false) }
                            revision++; menuOpen = false
                            Toast.makeText(context, "已全部禁用匹配失败提示", Toast.LENGTH_SHORT).show()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("重置所有配置") },
                        leadingIcon = { Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp)) },
                        onClick = {
                            TmdbStore.resetAllSourceMatch()
                            TmdbStore.resetAllSourceMatchPrompt()
                            revision++; menuOpen = false
                            Toast.makeText(context, "已重置所有配置", Toast.LENGTH_SHORT).show()
                        },
                    )
                }
            }
        }

        // 搜索框 + 统计
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("搜索站源名称...", fontSize = 14.sp) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(20.dp)) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Clear, contentDescription = "清空", modifier = Modifier.size(20.dp))
                        }
                    }
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = scheme.surfaceContainerHighest.copy(alpha = 0.5f),
                    unfocusedContainerColor = scheme.surfaceContainerHighest.copy(alpha = 0.5f),
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            Surface(
                color = scheme.primaryContainer.copy(alpha = 0.5f),
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(
                    "$enabledCount/${allSources.size}",
                    color = scheme.onPrimaryContainer,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }

        if (allSources.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(bottom = 100.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Rounded.Source, null, Modifier.size(64.dp), tint = scheme.onSurfaceVariant.copy(alpha = 0.5f))
                Spacer(Modifier.height(16.dp))
                Text("暂无站源", color = scheme.onSurfaceVariant, fontSize = 16.sp)
            }
        } else if (filtered.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(bottom = 100.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Rounded.SearchOff, null, Modifier.size(64.dp), tint = scheme.onSurfaceVariant.copy(alpha = 0.5f))
                Spacer(Modifier.height(16.dp))
                Text("未找到匹配的站源", color = scheme.onSurfaceVariant, fontSize = 16.sp)
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 116.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filtered, key = { it.key }) { source ->
                    SourceMatchCard(source = source, revision = revision, onChange = { revision++ })
                }
            }
        }
    }
}

@Composable
private fun SourceMatchCard(source: SourceRow, revision: Int, onChange: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val enabled = remember(source.key, revision) { TmdbStore.isSourceMatchEnabled(source.key) }
    val prompt = remember(source.key, revision) { TmdbStore.isSourceMatchPromptEnabled(source.key) }

    Surface(
        color = scheme.surfaceContainerLow,
        shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (enabled) scheme.primary.copy(alpha = 0.3f) else scheme.outline.copy(alpha = 0.2f),
        ),
    ) {
        Column(
            Modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable { TmdbStore.setSourceMatch(source.key, !enabled); onChange() },
        ) {
            // 主开关行
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Switch(
                    checked = enabled,
                    onCheckedChange = { TmdbStore.setSourceMatch(source.key, it); onChange() },
                    modifier = Modifier.width(40.dp).height(24.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            source.name,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (enabled) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.6f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!enabled) {
                            Spacer(Modifier.width(8.dp))
                            Surface(color = scheme.errorContainer.copy(alpha = 0.8f), shape = RoundedCornerShape(4.dp)) {
                                Text(
                                    "已禁用",
                                    fontSize = 10.sp,
                                    color = scheme.onErrorContainer,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (enabled) "点击视频时自动匹配 TMDB" else "点击视频时跳过 TMDB 匹配",
                        fontSize = 11.sp,
                        color = scheme.onSurfaceVariant,
                    )
                }
                Icon(
                    if (enabled) Icons.Rounded.CheckCircle else Icons.Rounded.Cancel,
                    contentDescription = null,
                    tint = if (enabled) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(20.dp),
                )
            }

            // 匹配失败提示子项
            if (enabled) {
                Box(
                    Modifier
                        .padding(horizontal = 16.dp)
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(scheme.outlineVariant.copy(alpha = 0.3f)),
                )
                Row(
                    Modifier
                        .clickable { TmdbStore.setSourceMatchPrompt(source.key, !prompt); onChange() }
                        .padding(start = 68.dp, top = 8.dp, end = 16.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.HelpOutline, null, Modifier.size(14.dp), tint = scheme.onSurfaceVariant)
                            Spacer(Modifier.width(4.dp))
                            Text("匹配失败提示", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            if (prompt) "匹配失败时显示弹窗，可手动搜索或跳过" else "匹配失败时直接进入播放页，不显示弹窗",
                            fontSize = 10.sp,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = prompt,
                        onCheckedChange = { TmdbStore.setSourceMatchPrompt(source.key, it); onChange() },
                        modifier = Modifier.width(32.dp).height(20.dp),
                    )
                }
            }
        }
    }
}
