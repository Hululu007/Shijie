package com.github.tvbox.osc.mobile.plugins.market

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.plugins.*
import com.github.tvbox.osc.mobile.ui.theme.themedShape
import kotlinx.coroutines.delay

/** Master/detail companion with per-component ambient glow and pinned install bar. */
@Composable
internal fun MarketDetailPanel(
    entry: MarketEntry,
    state: PluginMarketState,
    onInstall: (MarketEntry, MarketVersion) -> Unit,
    onBack: () -> Unit,
    embedded: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val accent = pluginAccent(entry.id, entry.kind)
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
    var copied by remember(entry.id, selectedName, selectedAbi) { mutableStateOf(false) }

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
            selectedAbi = releases.firstOrNull { state.compatibility(it) == null }?.abi
                ?: releases.firstOrNull()?.abi.orEmpty()
        }
    }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }

    Column(Modifier.fillMaxSize().pluginAmbientGlow(accent, strength = if (pluginUiDark()) 0.12f else 0.10f)) {
        // Header bar
        Row(
            Modifier.fillMaxWidth()
                .padding(start = 18.dp, end = if (embedded) 18.dp else 10.dp, top = if (embedded) 14.dp else 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "组件详情",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                modifier = Modifier.weight(1f),
            )
            PluginChip(marketCategory(entry), tone = PluginTone.Neutral)
            if (!embedded) {
                Spacer(Modifier.width(6.dp))
                PluginIconAction(
                    icon = Icons.Rounded.Close,
                    description = "关闭详情",
                    onClick = onBack,
                    filled = true,
                )
            }
        }

        // Scrollable body
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
                .padding(horizontal = 18.dp, vertical = if (embedded) 10.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Hero row
            Row(verticalAlignment = Alignment.CenterVertically) {
                MarketIcon(entry, Modifier.size(if (embedded) 52.dp else 58.dp), state.proxyPrefix)
                Column(Modifier.weight(1f).padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        entry.name,
                        fontSize = if (embedded) 18.sp else 20.sp,
                        lineHeight = if (embedded) 24.sp else 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        when {
                            entry.kind == "host" && !state.hostVersionKnown -> PluginChip(state.hostVersionLabel, tone = PluginTone.Neutral)
                            updateVersion != null -> PluginChip("可更新至 v$updateVersion", tone = PluginTone.Accent, icon = Icons.Rounded.SystemUpdateAlt)
                            installed != null -> PluginChip("已安装 v$installed", tone = PluginTone.Success, icon = Icons.Rounded.CheckCircleOutline)
                            else -> PluginChip("尚未安装", tone = PluginTone.Neutral)
                        }
                    }
                }
            }

            if (entry.description.isNotBlank()) {
                Text(
                    entry.description,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = colors.onSurfaceVariant,
                )
            }

            // Version & architecture selector block
            Surface(
                Modifier.fillMaxWidth(),
                shape = themedShape(16.dp),
                color = colors.onSurface.copy(alpha = if (pluginUiDark()) 0.08f else 0.045f),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("版本与架构", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface, modifier = Modifier.weight(1f))
                        Text("${names.size} 个可用版本", fontSize = 11.sp, color = colors.onSurfaceVariant)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1.1f)) {
                            DetailSelectorButton(
                                icon = Icons.Rounded.History,
                                value = if (selectedName.isNotBlank()) "v$selectedName" else "选择版本",
                                onClick = { versionMenu = true },
                            )
                            DropdownMenu(versionMenu, onDismissRequest = { versionMenu = false }, modifier = Modifier.heightIn(max = 300.dp)) {
                                names.forEach { name ->
                                    DropdownMenuItem(
                                        text = {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Text("v$name", fontWeight = if (name == selectedName) FontWeight.SemiBold else FontWeight.Normal)
                                                if (name == installed) PluginChip("当前", tone = PluginTone.Success)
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
                                        trailingIcon = if (name == selectedName) ({ Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = colors.primary) }) else null,
                                    )
                                }
                            }
                        }
                        Box(Modifier.weight(1f)) {
                            DetailSelectorButton(
                                icon = Icons.Rounded.Memory,
                                value = version?.abi.orEmpty().ifBlank { "架构" },
                                onClick = { architectureMenu = true },
                            )
                            DropdownMenu(architectureMenu, onDismissRequest = { architectureMenu = false }) {
                                releases.map { it.abi }.distinct().forEach { abi ->
                                    DropdownMenuItem(
                                        text = { Text(abi, fontWeight = if (abi == version?.abi) FontWeight.SemiBold else FontWeight.Normal) },
                                        onClick = { selectedAbi = abi; architectureMenu = false },
                                        trailingIcon = if (abi == version?.abi) ({ Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = colors.primary) }) else null,
                                    )
                                }
                            }
                        }
                    }
                    if (incompatibility != null) {
                        PluginBanner(
                            message = incompatibility,
                            tone = PluginTone.Danger,
                            icon = Icons.Rounded.WarningAmber,
                        )
                    }
                }
            }

            // Specs grid
            version?.let { release ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DetailMetricTile(
                            label = "当前安装",
                            value = if (entry.kind == "host" && !state.hostVersionKnown) "未标记" else installed?.let { "v$it" } ?: "未安装",
                            modifier = Modifier.weight(1f),
                        )
                        DetailMetricTile(
                            label = "所选版本",
                            value = "v${release.version}",
                            modifier = Modifier.weight(1f),
                            highlight = true,
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DetailMetricTile(
                            label = "安装包大小",
                            value = marketBytes(release.size),
                            modifier = Modifier.weight(1f),
                        )
                        DetailMetricTile(
                            label = "发布日期",
                            value = release.publishedAt.take(10).ifBlank { "未提供" },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (release.minHostVersion != null || release.maxHostVersion != null) {
                        val requirement = buildString {
                            release.minHostVersion?.let { append("≥ v").append(it) }
                            release.maxHostVersion?.let { if (isNotEmpty()) append(" · "); append("≤ v").append(it) }
                        }
                        Surface(
                            Modifier.fillMaxWidth(),
                            shape = themedShape(14.dp),
                            color = colors.onSurface.copy(alpha = if (pluginUiDark()) 0.08f else 0.045f),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("本体版本要求", fontSize = 12.sp, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
                                Text(requirement, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                            }
                        }
                    }
                }

                // Release notes
                if (release.notes.isNotBlank()) {
                    Surface(
                        Modifier.fillMaxWidth(),
                        shape = themedShape(16.dp),
                        color = colors.onSurface.copy(alpha = if (pluginUiDark()) 0.08f else 0.045f),
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.Notes, null, Modifier.size(16.dp), tint = colors.primary)
                                Text("版本说明", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                            }
                            Text(release.notes, fontSize = 13.sp, lineHeight = 21.sp, color = colors.onSurfaceVariant)
                        }
                    }
                }

                // Copy raw link
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                    PluginButton(
                        text = if (copied) "已复制下载链接" else "复制原始下载链接",
                        onClick = {
                            clipboard.setText(AnnotatedString(release.url))
                            copied = true
                        },
                        style = if (copied) PluginButtonStyle.Tonal else PluginButtonStyle.Soft,
                        icon = if (copied) Icons.Rounded.Check else Icons.Rounded.Link,
                        height = 36.dp,
                    )
                }
            }
        }

        // Pinned bottom install bar
        HorizontalDivider(thickness = 0.5.dp, color = colors.outlineVariant.copy(alpha = 0.55f))
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = if (embedded) 12.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val actionLabel = when {
                state.busy -> "正在处理下载与安装…"
                incompatibility != null -> "此版本暂不兼容"
                installed == version?.version -> "重新下载并安装"
                installed != null && version != null && compareMarketVersions(version.version, installed) < 0 -> "下载并安装历史版本"
                installed != null && version != null -> "升级至 v${version.version}"
                else -> "下载并安装 v${version?.version.orEmpty()}"
            }
            PluginButton(
                text = actionLabel,
                onClick = { version?.let { onInstall(entry, it) } },
                modifier = Modifier.fillMaxWidth(),
                style = PluginButtonStyle.Primary,
                icon = if (entry.kind == "host") Icons.Rounded.InstallMobile else Icons.Rounded.Download,
                enabled = version != null && incompatibility == null && !state.busy,
                loading = state.busy,
                height = 46.dp,
            )
            if (!embedded) {
                Text(
                    if (entry.kind == "host") "下载完成后自动调起 Android 系统安装器"
                    else "官方签名校验后自动安装 · 重新打开应用生效",
                    modifier = Modifier.fillMaxWidth(),
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    textAlign = TextAlign.Center,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DetailSelectorButton(icon: ImageVector, value: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(40.dp),
        shape = themedShape(12.dp),
        color = colors.surfaceContainer,
    ) {
        Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(16.dp), tint = colors.primary)
            Text(
                value,
                modifier = Modifier.weight(1f).padding(horizontal = 7.dp),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Rounded.ExpandMore, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun DetailMetricTile(label: String, value: String, modifier: Modifier = Modifier, highlight: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val dark = pluginUiDark()
    Column(
        modifier.clip(themedShape(14.dp))
            .background(
                if (highlight) colors.primary.copy(alpha = if (dark) 0.20f else 0.10f)
                else colors.onSurface.copy(alpha = if (dark) 0.08f else 0.045f),
            )
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(label, fontSize = 11.sp, color = colors.onSurfaceVariant)
        Text(
            value,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = if (highlight) colors.primary else colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
