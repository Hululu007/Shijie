package com.github.tvbox.osc.mobile.plugins.market

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.theme.themedShape

/** A compact master/detail companion; the action stays visible while release information scrolls. */
@Composable
internal fun MarketDetailPanel(
    entry: MarketEntry,
    state: PluginMarketState,
    onInstall: (MarketEntry, MarketVersion) -> Unit,
    onBack: () -> Unit,
    embedded: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val installed = state.installedVersion(entry)
    val updateVersion = state.updateFor(entry)?.latestVersion
    val recommended = entry.versions.firstOrNull { it.version == updateVersion && state.compatibility(it) == null }
        ?: entry.versions.firstOrNull { it.version == updateVersion && (it.abi in state.supportedAbis || it.abi in setOf("universal", "all", "any")) }
        ?: entry.versions.firstOrNull { it.version == updateVersion }
        ?: entry.versions.firstOrNull { state.compatibility(it) == null }
        ?: entry.versions.firstOrNull()
    var selectedName by rememberSaveable(entry.id) { mutableStateOf(recommended?.version.orEmpty()) }
    var selectedAbi by rememberSaveable(entry.id) { mutableStateOf(recommended?.abi.orEmpty()) }
    var versionMenu by remember { mutableStateOf(false) }
    var architectureMenu by remember { mutableStateOf(false) }
    val releases = entry.versions.filter { it.version == selectedName }
    val version = releases.firstOrNull { it.abi == selectedAbi } ?: releases.firstOrNull()
    val incompatibility = version?.let(state::compatibility)
    val names = entry.versions.map { it.version }.distinct()
    val clipboard = LocalClipboardManager.current
    val scroll = rememberScrollState()
    LaunchedEffect(entry.id) {
        versionMenu = false
        architectureMenu = false
        scroll.scrollTo(0)
    }
    LaunchedEffect(entry.versions) {
        if (entry.versions.none { it.version == selectedName }) {
            selectedName = recommended?.version.orEmpty()
            selectedAbi = recommended?.abi.orEmpty()
        } else if (releases.none { it.abi == selectedAbi }) {
            selectedAbi = releases.firstOrNull { state.compatibility(it) == null }?.abi ?: releases.firstOrNull()?.abi.orEmpty()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().height(if (embedded) 30.dp else 46.dp)
                .padding(start = if (embedded) 18.dp else 4.dp, end = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!embedded) IconButton(onClick = onBack, modifier = Modifier.size(42.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回市场列表", Modifier.size(21.dp))
            }
            Text("插件详情", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(marketCategory(entry), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.4f))
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
                .padding(start = 18.dp, end = 18.dp, top = if (embedded) 12.dp else 17.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(if (embedded) 12.dp else 17.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MarketIcon(entry, Modifier.size(44.dp), state.proxyPrefix)
                Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(entry.name, style = MaterialTheme.typography.titleLarge, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(if (entry.kind == "host" && !state.hostVersionKnown) state.hostVersionLabel else installed?.let { "已安装 $it" } ?: "尚未安装", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            if (!embedded && entry.description.isNotBlank()) Text(entry.description, fontSize = 13.sp, lineHeight = 19.sp, color = colors.onSurfaceVariant)

            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                if (!embedded) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("版本与架构", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text("${names.size} 个历史版本", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1.1f)) {
                        OutlinedButton(
                            onClick = { versionMenu = true },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
                            shape = themedShape(10.dp), border = BorderStroke(1.dp, colors.outlineVariant),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Icon(Icons.Rounded.History, null, Modifier.size(17.dp))
                            Text(selectedName, Modifier.weight(1f).padding(horizontal = 7.dp), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Start, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.Rounded.ExpandMore, null, Modifier.size(17.dp))
                        }
                        DropdownMenu(versionMenu, onDismissRequest = { versionMenu = false }, modifier = Modifier.heightIn(max = 300.dp)) {
                            names.forEach { name ->
                                DropdownMenuItem(
                                    text = {
                                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(name, style = MaterialTheme.typography.bodyMedium)
                                            if (name == installed) Text("当前安装", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                                        }
                                    },
                                    onClick = {
                                        selectedName = name
                                        val variants = entry.versions.filter { it.version == name }
                                        selectedAbi = variants.firstOrNull { it.abi == selectedAbi }?.abi
                                            ?: variants.firstOrNull { state.compatibility(it) == null }?.abi
                                            ?: variants.firstOrNull()?.abi.orEmpty()
                                        versionMenu = false
                                    },
                                    trailingIcon = if (name == selectedName) ({ Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)) }) else null,
                                )
                            }
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { architectureMenu = true },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
                            shape = themedShape(10.dp), border = BorderStroke(1.dp, colors.outlineVariant),
                            contentPadding = PaddingValues(horizontal = 9.dp, vertical = 8.dp),
                        ) {
                            Text(version?.abi.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Start, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.Rounded.ExpandMore, null, Modifier.size(17.dp))
                        }
                        DropdownMenu(architectureMenu, onDismissRequest = { architectureMenu = false }) {
                            releases.map { it.abi }.distinct().forEach { abi ->
                                DropdownMenuItem(text = { Text(abi) }, onClick = { selectedAbi = abi; architectureMenu = false },
                                    trailingIcon = if (abi == version?.abi) ({ Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)) }) else null)
                            }
                        }
                    }
                }
                if (incompatibility != null) {
                    Row(Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Rounded.Info, null, Modifier.padding(top = 1.dp).size(16.dp), tint = colors.error)
                        Text(incompatibility, fontSize = 12.sp, lineHeight = 18.sp, color = colors.error)
                    }
                }
            }
            if (embedded && entry.description.isNotBlank()) Text(entry.description, fontSize = 13.sp, lineHeight = 19.sp, color = colors.onSurfaceVariant)

            version?.let { release ->
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VersionValue("当前安装", if (entry.kind == "host" && !state.hostVersionKnown) "组件版本未标记" else installed ?: "未安装", Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
                    VersionValue("所选版本", release.version, Modifier.weight(1f), selected = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    VersionValue("下载大小", marketBytes(release.size), Modifier.weight(1f))
                    VersionValue("发布时间", release.publishedAt.take(10).ifBlank { "未提供" }, Modifier.weight(1f))
                }
                if (release.minHostVersion != null || release.maxHostVersion != null) {
                    val requirement = buildString {
                        release.minHostVersion?.let { append("≥ ").append(it) }
                        release.maxHostVersion?.let { if (isNotEmpty()) append(" · "); append("≤ ").append(it) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("本体要求", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        Text(requirement, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
                    }
                }
                if (release.notes.isNotBlank()) {
                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("版本说明", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(release.notes, fontSize = 13.sp, lineHeight = 21.sp, color = colors.onSurfaceVariant)
                    }
                }
                TextButton(onClick = { clipboard.setText(AnnotatedString(release.url)) }, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)) {
                    Icon(Icons.Rounded.Link, null, Modifier.size(17.dp))
                    Text("复制原始下载链接", Modifier.padding(start = 7.dp), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (embedded) 8.dp else 11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                onClick = { version?.let { onInstall(entry, it) } }, enabled = version != null && incompatibility == null && !state.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp), shape = themedShape(11.dp),
            ) {
                Icon(if (entry.kind == "host") Icons.Rounded.InstallMobile else Icons.Rounded.Download, null, Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
                Text(when {
                    state.busy -> "正在处理下载与安装"
                    incompatibility != null -> "此版本暂不兼容"
                    installed == version?.version -> "重新下载并安装"
                    installed != null && version != null && compareMarketVersions(version.version, installed) < 0 -> "下载并安装历史版本"
                    else -> "下载并安装 ${version?.version.orEmpty()}"
                }, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!embedded) Text(
                if (entry.kind == "host") "下载完成后打开 Android 系统安装器" else "校验后自动安装 · 重新打开应用后生效",
                Modifier.fillMaxWidth(), fontSize = 10.sp, lineHeight = 14.sp, textAlign = TextAlign.Center,
                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun VersionValue(label: String, value: String, modifier: Modifier = Modifier, selected: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
