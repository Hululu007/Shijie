package com.github.tvbox.osc.mobile.ui.tmdb

import com.github.tvbox.osc.mobile.ui.adaptive.adaptivePage
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Source
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.itemsIndexed
import com.github.tvbox.osc.mobile.ui.settings.SettingsEmpty
import com.github.tvbox.osc.mobile.ui.settings.SettingsGroupTitle
import com.github.tvbox.osc.mobile.ui.settings.SettingsSwitchRow
import com.github.tvbox.osc.mobile.ui.settings.SettingsTextField
import com.github.tvbox.osc.mobile.ui.settings.SettingsTopBar
import com.github.tvbox.osc.mobile.ui.settings.SettingsTopIcon
import com.github.tvbox.osc.mobile.ui.settings.settingsGroupItem
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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

    // 横屏/平板：让开挖孔，整页限宽居中
    Column(Modifier.fillMaxSize().adaptivePage()) {
        // 顶栏 + 批量菜单
        SettingsTopBar(title = "站源 TMDB 匹配", onBack = onBack) {
            var menuOpen by remember { mutableStateOf(false) }
            Box {
                SettingsTopIcon(Icons.Rounded.MoreVert, "批量操作") { menuOpen = true }
                BaseThemeOverlay {
                val scheme = MaterialTheme.colorScheme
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
        }

        // 搜索框 + 统计
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = "搜索站源名称",
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(20.dp)) },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Clear, contentDescription = "清空", modifier = Modifier.size(20.dp))
                        }
                    }
                } else {
                    null
                },
                modifier = Modifier.weight(1f),
            )
        }

        if (allSources.isEmpty()) {
            SettingsEmpty(Icons.Rounded.Source, "暂无站源", detail = "先在「接口配置」里添加并切换接口")
        } else if (filtered.isEmpty()) {
            SettingsEmpty(Icons.Rounded.SearchOff, "没有匹配的站源", action = "清空搜索", onAction = { query = "" })
        } else {
            LazyColumn(
                Modifier.fillMaxSize().imePadding(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                ),
            ) {
                item(key = "summary") {
                    SettingsGroupTitle("已启用 $enabledCount / ${allSources.size} 个站源，点右上角可批量操作")
                }
                itemsIndexed(filtered, key = { _, it -> it.key }) { index, source ->
                    SourceMatchRow(
                        source = source,
                        revision = revision,
                        first = index == 0,
                        last = index == filtered.lastIndex,
                        onChange = { revision++ },
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceMatchRow(source: SourceRow, revision: Int, first: Boolean, last: Boolean, onChange: () -> Unit) {
    val enabled = remember(source.key, revision) { TmdbStore.isSourceMatchEnabled(source.key) }
    val prompt = remember(source.key, revision) { TmdbStore.isSourceMatchPromptEnabled(source.key) }
    Column(Modifier.fillMaxWidth().settingsGroupItem(first, last)) {
        SettingsSwitchRow(
            title = source.name,
            subtitle = if (enabled) "点击视频时自动匹配 TMDB" else "点击视频时跳过 TMDB 匹配",
            checked = enabled,
            onCheckedChange = { TmdbStore.setSourceMatch(source.key, it); onChange() },
            divider = enabled || !last,
        )
        if (enabled) {
            SettingsSwitchRow(
                title = "匹配失败提示",
                subtitle = if (prompt) "匹配失败时弹窗，可手动搜索或跳过" else "匹配失败直接进入播放页",
                checked = prompt,
                onCheckedChange = { TmdbStore.setSourceMatchPrompt(source.key, it); onChange() },
                modifier = Modifier.padding(start = 16.dp),
                divider = !last,
            )
        }
    }
}
