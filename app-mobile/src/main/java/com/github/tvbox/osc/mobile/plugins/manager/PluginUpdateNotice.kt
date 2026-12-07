package com.github.tvbox.osc.mobile.plugins.manager

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.ui.theme.themedShape

/** Shared by the full home UI and the host's standalone file browser. */
@Composable
internal fun PluginUpdateNotice(
    names: List<String>, onOpenMarket: () -> Unit, modifier: Modifier = Modifier,
    onDismiss: () -> Unit = {}, onIgnoreVersions: () -> Unit = {}, onDisableNotices: () -> Unit = {},
) {
    if (names.isEmpty()) return
    var menu by remember { mutableStateOf(false) }
    Surface(
        onClick = onOpenMarket, modifier = modifier.widthIn(max = 640.dp).fillMaxWidth(),
        shape = themedShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer,
        tonalElevation = 4.dp, shadowElevation = 3.dp,
    ) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.SystemUpdateAlt, null, Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("${names.size} 项更新可用", style = MaterialTheme.typography.titleSmall)
                Text("${names.joinToString("、")} · 前往插件市场", style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.MoreVert, "更新提醒选项", Modifier.size(19.dp))
                }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("忽略这些版本") }, onClick = { menu = false; onIgnoreVersions() })
                    DropdownMenuItem(text = { Text("不再在首页提示") }, onClick = { menu = false; onDisableNotices() })
                }
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Close, "本次关闭更新提醒", Modifier.size(19.dp))
            }
        }
    }
}
