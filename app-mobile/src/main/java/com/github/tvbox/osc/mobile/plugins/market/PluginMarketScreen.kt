package com.github.tvbox.osc.mobile.plugins.market

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.tvbox.osc.mobile.ui.theme.themedShape
import java.util.Locale
import coil3.compose.AsyncImage
import coil3.request.ImageRequest

private val marketCategories = listOf("全部", "可更新", "本体", "界面", "运行环境", "播放引擎", "扩展功能")

/** Host-owned so the market is available before the optional UI is installed. */
@Composable
internal fun PluginMarketScreen(
    state: PluginMarketState,
    onBack: () -> Unit,
    onSaveSource: (String, String) -> Unit,
    onRefresh: () -> Unit,
    onInstall: (MarketEntry, MarketVersion) -> Unit,
    onCancel: () -> Unit,
    onDismissMessage: () -> Unit,
    onResumeApkInstall: () -> Unit,
    onClose: () -> Unit = {},
    onHomeUpdateNoticesChange: (Boolean) -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("全部") }
    var architecture by rememberSaveable { mutableStateOf("全部架构") }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var showSource by rememberSaveable { mutableStateOf(false) }
    var confirmation by remember { mutableStateOf<Pair<MarketEntry, MarketVersion>?>(null) }
    val entries = state.catalog?.entries.orEmpty()
    val selected = entries.firstOrNull { it.id == selectedId }
    val architectures = remember(entries) { listOf("全部架构") + entries.flatMap { it.versions.map { v -> v.abi } }.distinct() }
    val visible = remember(entries, query, category, architecture, state.updates) {
        entries.filter { entry ->
            (category == "全部" || (category == "可更新" && state.updateFor(entry) != null) || marketCategory(entry) == category) &&
                (query.isBlank() || listOf(entry.name, entry.id, entry.description).any { it.contains(query.trim(), true) }) &&
                (architecture == "全部架构" || entry.versions.any { it.abi == architecture })
        }
    }
    val install: (MarketEntry, MarketVersion) -> Unit = { entry, version ->
        val installed = state.installedVersion(entry)
        if (installed != null && compareMarketVersions(version.version, installed) < 0) confirmation = entry to version
        else onInstall(entry, version)
    }

    Surface(Modifier.fillMaxSize(), color = colors.background) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            val landscape = maxWidth > maxHeight && maxWidth >= 600.dp
            val listWidth = (maxWidth * 0.39f).coerceIn(270.dp, 380.dp)
            val detailEntry = visible.firstOrNull { it.id == selectedId } ?: visible.firstOrNull()
            BackHandler { if (!landscape && selectedId != null) selectedId = null else onBack() }
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().height(if (landscape) 56.dp else 72.dp).padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回插件管理", Modifier.size(23.dp)) }
                    Column(if (landscape) Modifier.width(172.dp) else Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("插件市场", fontSize = 23.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
                        Row(Modifier.clickable { showSource = true }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                state.catalog?.name?.let { if (state.cached) "$it · 缓存" else it } ?: "尚未连接市场 · 配置来源",
                                fontSize = 11.sp, lineHeight = 15.sp, color = colors.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(Icons.Rounded.ExpandMore, null, Modifier.padding(start = 3.dp).size(13.dp), tint = colors.onSurfaceVariant)
                        }
                    }
                    if (landscape) MarketSearch(query, onChange = { query = it }, modifier = Modifier.weight(1f).padding(start = 10.dp, end = 12.dp), compact = true)
                    IconButton(onClick = onRefresh, enabled = state.sourceUrl.isNotBlank() && !state.loading) {
                        if (state.loading) CircularProgressIndicator(Modifier.size(19.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.Refresh, "刷新市场", Modifier.size(22.dp))
                    }
                    IconButton(onClick = { showSource = true }) { Icon(Icons.Rounded.Tune, "市场源与下载线路", Modifier.size(22.dp)) }
                }
                if (state.busy) MarketTransfer(state, onCancel)
                state.message?.let { MarketNotice(it, state.error, onDismissMessage, state.restartRequired, onClose) }
                if (state.pendingApk && !state.busy) {
                    Surface(color = colors.primaryContainer, shape = themedShape(12.dp), modifier = Modifier.padding(horizontal = 20.dp, vertical = 5.dp)) {
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.InstallMobile, null, Modifier.size(19.dp), tint = colors.onPrimaryContainer)
                            Text("本体已下载，继续系统安装", Modifier.weight(1f).padding(horizontal = 9.dp), style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = onResumeApkInstall) { Text("安装") }
                        }
                    }
                }
                if (state.catalog == null) {
                    MarketEmpty(state, Modifier.weight(1f), onSource = { showSource = true }, onRefresh = onRefresh)
                } else {
                    if (!landscape) MarketSearch(query, onChange = { query = it }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp))
                    MarketCategoryTabs(category, state.updates.size, onSelect = { category = it; selectedId = null }, compact = landscape)
                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.45f))
                    if (landscape) {
                        Row(Modifier.weight(1f).fillMaxWidth().padding(start = 10.dp, end = 16.dp, bottom = 12.dp, top = 8.dp)) {
                            Column(Modifier.width(listWidth).fillMaxHeight()) {
                                MarketListMeta(visible.size, architecture, architectures, onArchitecture = { architecture = it; selectedId = null })
                                MarketEntries(visible, state, Modifier.weight(1f), selectedId = detailEntry?.id, onDetails = { selectedId = it.id }, onInstall = install)
                            }
                            VerticalDivider(Modifier.fillMaxHeight().padding(horizontal = 10.dp), color = colors.outlineVariant.copy(alpha = 0.4f))
                            Surface(Modifier.weight(1f).fillMaxHeight(), shape = themedShape(14.dp), color = colors.surface) {
                                if (detailEntry != null) MarketDetailPanel(detailEntry, state, install, onBack = {}, embedded = true)
                                else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text("选择组件，查看版本详情", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                }
                            }
                        }
                    } else {
                        MarketListMeta(visible.size, architecture, architectures, onArchitecture = { architecture = it; selectedId = null })
                        MarketEntries(visible, state, Modifier.weight(1f).padding(horizontal = 8.dp), onDetails = { selectedId = it.id }, onInstall = install)
                        if (selected != null) {
                            Dialog(onDismissRequest = { selectedId = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                                Surface(Modifier.widthIn(max = 620.dp).fillMaxWidth().fillMaxHeight(0.94f).padding(horizontal = 10.dp), shape = themedShape(20.dp), color = colors.surface) {
                                    MarketDetailPanel(selected, state, install, onBack = { selectedId = null })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (showSource) MarketSourceDialog(state, onDismiss = { showSource = false }, onSave = { address, prefix -> onSaveSource(address, prefix); showSource = false }, onHomeUpdateNoticesChange = onHomeUpdateNoticesChange)
    confirmation?.let { (entry, version) ->
        AlertDialog(
            onDismissRequest = { confirmation = null }, icon = { Icon(Icons.Rounded.History, null) }, title = { Text("安装历史版本？") },
            text = { Text("将${entry.name}从 ${state.installedVersion(entry)} 切换至 ${version.version}。" + if (entry.kind == "host") " Android 可能拒绝覆盖安装较低版本，安装前请留意系统提示。" else " 插件仍会经过签名和依赖检查，安装后重新打开应用生效。") },
            confirmButton = { TextButton(onClick = { confirmation = null; onInstall(entry, version) }) { Text("下载并安装") } },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun MarketCategoryTabs(selected: String, updateCount: Int, onSelect: (String) -> Unit, compact: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    LazyRow(
        modifier = Modifier.fillMaxWidth().height(if (compact) 40.dp else 49.dp),
        contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        items(marketCategories) { category ->
            val active = category == selected
            Box(Modifier.height(if (compact) 40.dp else 49.dp).clickable { onSelect(category) }.padding(bottom = 7.dp)) {
                Row(Modifier.align(Alignment.Center).padding(bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(category, fontSize = 13.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, color = if (active) colors.primary else colors.onSurfaceVariant)
                    if (category == "可更新" && updateCount > 0) Text(updateCount.toString(), fontSize = 10.sp, lineHeight = 14.sp,
                        color = colors.primary, modifier = Modifier.padding(start = 5.dp).clip(CircleShape).background(colors.primary.copy(alpha = 0.1f)).padding(horizontal = 5.dp, vertical = 1.dp))
                }
                if (active) Box(Modifier.align(Alignment.BottomCenter).width(22.dp).height(3.dp).clip(CircleShape).background(colors.primary))
            }
        }
    }
}

@Composable
private fun MarketSearch(query: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.height(if (compact) 44.dp else 50.dp).clip(themedShape(12.dp)).background(colors.surfaceVariant.copy(alpha = 0.68f)).padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
        BasicTextField(
            value = query, onValueChange = onChange, singleLine = true, cursorBrush = SolidColor(colors.primary),
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, color = colors.onSurface),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            modifier = Modifier.weight(1f).padding(start = 10.dp),
            decorationBox = { field -> Box { if (query.isEmpty()) Text("搜索插件名称或功能", fontSize = 13.sp, color = colors.onSurfaceVariant); field() } },
        )
        if (query.isNotEmpty()) IconButton(onClick = { onChange("") }, modifier = Modifier.size(32.dp)) { Icon(Icons.Rounded.Close, "清除搜索", Modifier.size(17.dp)) }
    }
}

@Composable
private fun MarketListMeta(count: Int, architecture: String, architectures: List<String>, onArchitecture: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().height(40.dp).padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$count 个组件", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        ArchitecturePicker(architecture, architectures, onChange = onArchitecture)
    }
}

@Composable
private fun ArchitecturePicker(value: String, choices: List<String>, onChange: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }, contentPadding = PaddingValues(horizontal = 5.dp, vertical = 3.dp), modifier = Modifier.height(34.dp)) {
            Text(value, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(Icons.Rounded.ExpandMore, null, Modifier.padding(start = 3.dp).size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            choices.forEach { choice -> DropdownMenuItem(text = { Text(choice) }, onClick = { expanded = false; onChange(choice) }, trailingIcon = if (choice == value) ({ Icon(Icons.Rounded.Check, null) }) else null) }
        }
    }
}

@Composable
private fun MarketEntries(entries: List<MarketEntry>, state: PluginMarketState, modifier: Modifier, selectedId: String? = null, onDetails: (MarketEntry) -> Unit, onInstall: (MarketEntry, MarketVersion) -> Unit) {
    if (entries.isEmpty()) {
        Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Icons.Rounded.ManageSearch, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp)); Text("没有找到组件", style = MaterialTheme.typography.titleSmall)
            Text("试试其他名称、分类或架构", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        }
    } else LazyColumn(modifier, contentPadding = PaddingValues(bottom = 20.dp)) {
        itemsIndexed(entries, key = { _, entry -> entry.id }) { index, entry ->
            MarketEntryRow(entry, state, entry.id == selectedId, onDetails = { onDetails(entry) }, onInstall = onInstall)
            if (index != entries.lastIndex) HorizontalDivider(Modifier.padding(start = 68.dp, end = 12.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), thickness = 0.5.dp)
        }
    }
}

@Composable
private fun MarketEntryRow(entry: MarketEntry, state: PluginMarketState, selected: Boolean, onDetails: () -> Unit, onInstall: (MarketEntry, MarketVersion) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val update = state.updateFor(entry)
    val installed = state.installedVersion(entry)
    val recommended = if (update != null) entry.versions.firstOrNull { it.version == update.latestVersion && state.compatibility(it) == null }
        else entry.versions.firstOrNull { state.compatibility(it) == null }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 108.dp).clip(themedShape(10.dp))
            .background(if (selected) colors.primary.copy(alpha = 0.055f) else Color.Transparent)
            .clickable(onClick = onDetails).padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MarketIcon(entry, Modifier.size(44.dp), state.proxyPrefix)
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 9.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(entry.name, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(entry.description, fontSize = 12.sp, lineHeight = 17.sp, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(when {
                update != null -> "$installed → ${update.latestVersion}"
                installed != null -> "已安装 v$installed"
                else -> "${entry.versions.map { it.version }.distinct().size} 个版本 · v${entry.versions.firstOrNull()?.version.orEmpty()}"
            }, fontSize = 11.sp, lineHeight = 15.sp, color = if (update != null) colors.primary else colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            when {
                recommended != null && (installed == null || update != null) -> FilledTonalButton(
                    onClick = { onInstall(entry, recommended) }, enabled = !state.busy, modifier = Modifier.height(34.dp).defaultMinSize(minWidth = 62.dp, minHeight = 34.dp),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 5.dp), shape = themedShape(10.dp),
                ) { Text(if (update != null) "更新" else "获取", fontSize = 12.sp, lineHeight = 16.sp) }
                update != null -> FilledTonalButton(onClick = onDetails, modifier = Modifier.height(34.dp), contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp), shape = themedShape(10.dp)) {
                    Text("查看要求", fontSize = 11.sp, lineHeight = 16.sp)
                }
                else -> Icon(Icons.Rounded.ChevronRight, null, Modifier.padding(end = 5.dp).height(30.dp).width(24.dp), tint = colors.onSurfaceVariant)
            }
            TextButton(onClick = onDetails, modifier = Modifier.height(24.dp), contentPadding = PaddingValues(horizontal = 3.dp, vertical = 0.dp)) {
                Text("所有版本", fontSize = 10.sp, lineHeight = 14.sp, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun MarketIcon(entry: MarketEntry, modifier: Modifier = Modifier, proxyPrefix: String = "") {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val address = remember(entry.icon, proxyPrefix) {
        entry.icon.takeIf { it.isNotBlank() }?.let { runCatching { marketDownloadAddress(it, proxyPrefix) }.getOrNull() }
    }
    var loaded by remember(address) { mutableStateOf(false) }
    val request = remember(context, address) { address?.let {
        ImageRequest.Builder(context).data(it).size(192).memoryCacheKey(it).diskCacheKey(it).build()
    } }
    val dark = colors.background.luminance() < 0.4f
    val base = when {
        entry.kind == "host" -> Color(0xFF5576BC)
        entry.id == "ui" -> Color(0xFF7764BA)
        entry.id in setOf("media3", "ijk") -> Color(0xFF168C9D)
        entry.id in setOf("node", "nodeprojects") -> Color(0xFF4F8A60)
        entry.id in setOf("java", "python", "quickjs") -> Color(0xFFB48935)
        entry.id in setOf("webpages", "web", "webview") -> Color(0xFF4E85BB)
        entry.id == "ssh" -> Color(0xFF607D91)
        entry.id == "zhuiju" -> Color(0xFFB76C89)
        else -> Color(0xFF708B9A)
    }
    Box(modifier.clip(themedShape(12.dp)).background(base.copy(alpha = if (dark) 0.18f else 0.10f)), contentAlignment = Alignment.Center) {
        if (!loaded) Icon(marketIcon(entry), null, Modifier.size(24.dp), tint = if (dark) lerp(base, Color.White, 0.3f) else base)
        if (request != null) AsyncImage(
            model = request, contentDescription = "${entry.name}图标", contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().alpha(if (loaded) 1f else 0f),
            onSuccess = { loaded = true }, onError = { loaded = false },
        )
    }
}

@Composable
internal fun MarketTag(label: String, accent: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Text(label, fontSize = 10.sp, color = if (accent) colors.primary else colors.onSurfaceVariant,
        modifier = Modifier.clip(CircleShape).background(if (accent) colors.primary.copy(alpha = 0.1f) else colors.surfaceVariant).padding(horizontal = 7.dp, vertical = 3.dp))
}

internal fun marketCategory(entry: MarketEntry): String = when {
    entry.kind == "host" -> "本体"
    entry.id == "ui" -> "界面"
    entry.id in setOf("java", "python", "node", "quickjs") -> "运行环境"
    entry.id in setOf("media3", "ijk") -> "播放引擎"
    else -> "扩展功能"
}

private fun marketIcon(entry: MarketEntry): ImageVector = when {
    entry.kind == "host" -> Icons.Rounded.InstallMobile
    entry.id == "ui" -> Icons.Rounded.Dashboard
    entry.id == "java" -> Icons.Rounded.Coffee
    entry.id == "python" -> Icons.Rounded.Terminal
    entry.id == "node" -> Icons.Rounded.Dns
    entry.id == "quickjs" -> Icons.Rounded.Javascript
    entry.id in setOf("media3", "ijk") -> Icons.Rounded.PlayCircle
    entry.id in setOf("webpages", "web", "webview") -> Icons.Rounded.Language
    entry.id == "ssh" -> Icons.Rounded.Terminal
    entry.id == "nodeprojects" -> Icons.Rounded.FolderOpen
    entry.id == "demo" -> Icons.Rounded.Calculate
    entry.id == "zhuiju" -> Icons.Rounded.CalendarMonth
    else -> Icons.Rounded.Extension
}

internal fun marketBytes(value: Long): String = when {
    value < 0 -> "大小未知"
    value < 1024 -> "$value B"
    value < 1024 * 1024 -> String.format(Locale.ROOT, "%.1f KB", value / 1024.0)
    else -> String.format(Locale.ROOT, "%.1f MB", value / (1024.0 * 1024.0))
}


@Composable
private fun MarketEmpty(state: PluginMarketState, modifier: Modifier, onSource: () -> Unit, onRefresh: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(96.dp).clip(themedShape(30.dp)).background(Brush.linearGradient(listOf(colors.primaryContainer, colors.primary.copy(alpha = 0.08f)))), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Storefront, null, Modifier.size(48.dp), tint = colors.primary)
        }
        Spacer(Modifier.height(24.dp))
        Text(if (state.loading) "正在连接你的市场" else "连接一个插件市场", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        Text("添加一个 JSON 市场源，就能在这里浏览本体和插件，选择架构、历史版本并直接安装。", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 420.dp))
        Spacer(Modifier.height(24.dp))
        Button(onClick = onSource, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp), shape = themedShape(15.dp)) {
            Icon(Icons.Rounded.AddLink, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(if (state.sourceUrl.isBlank()) "添加 JSON 市场源" else "编辑市场源与线路")
        }
        if (state.sourceUrl.isNotBlank()) TextButton(onClick = onRefresh, enabled = !state.loading) { Text("重新连接") }
        Spacer(Modifier.height(18.dp)); Text("支持自建市场 · 加速线路可选", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun MarketTransfer(state: PluginMarketState, onCancel: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val progress = state.progress
    val name = state.catalog?.entries?.firstOrNull { it.id == progress?.entryId }?.name ?: "安装包"
    val phase = when (state.operation) {
        MarketOperation.DOWNLOADING -> "正在下载"
        MarketOperation.VERIFYING -> "正在校验"
        MarketOperation.INSTALLING -> "正在安装"
        else -> "准备中"
    }
    Surface(Modifier.padding(horizontal = 16.dp, vertical = 5.dp), color = colors.primaryContainer.copy(alpha = 0.6f), shape = themedShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Downloading, null, Modifier.size(21.dp), tint = colors.primary)
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text("$phase · $name ${progress?.version.orEmpty()}", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (progress != null && state.operation == MarketOperation.DOWNLOADING) Text("${marketBytes(progress.received)}${progress.total?.let { " / ${marketBytes(it)}" }.orEmpty()}", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
                if (state.operation == MarketOperation.DOWNLOADING) TextButton(onClick = onCancel, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) { Text("取消") }
            }
            val total = progress?.total
            if (total != null && total > 0 && state.operation == MarketOperation.DOWNLOADING) {
                LinearProgressIndicator(progress = { (progress.received.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            } else LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun MarketNotice(message: String, error: Boolean, onDismiss: () -> Unit, restart: Boolean, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.padding(horizontal = 16.dp, vertical = 5.dp), color = if (error) colors.errorContainer else colors.surfaceVariant, shape = themedShape(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (error) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircleOutline, null, Modifier.size(20.dp), tint = if (error) colors.onErrorContainer else colors.primary)
            Text(message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f).heightIn(max = 100.dp).verticalScroll(rememberScrollState()).padding(horizontal = 9.dp, vertical = 12.dp), color = if (error) colors.onErrorContainer else colors.onSurface)
            if (restart && !error) TextButton(onClick = onClose, contentPadding = PaddingValues(horizontal = 7.dp)) { Text("关闭应用", style = MaterialTheme.typography.labelMedium) }
            IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) { Icon(Icons.Rounded.Close, "关闭提示", Modifier.size(17.dp)) }
        }
    }
}

@Composable
private fun MarketSourceDialog(state: PluginMarketState, onDismiss: () -> Unit, onSave: (String, String) -> Unit, onHomeUpdateNoticesChange: (Boolean) -> Unit) {
    var address by rememberSaveable { mutableStateOf(state.sourceUrl) }
    var prefix by rememberSaveable { mutableStateOf(state.proxyPrefix) }
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss, icon = { Icon(Icons.Rounded.AddLink, null) }, title = { Text("市场源与下载线路") },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(15.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("首页更新提醒", style = MaterialTheme.typography.labelLarge)
                        Text("关闭后仍可在市场和插件管理查看更新", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    }
                    Switch(checked = state.homeUpdateNoticesEnabled, onCheckedChange = onHomeUpdateNoticesChange)
                }
                HorizontalDivider(color = colors.outlineVariant)
                Text("填写你信任的 JSON 市场地址。目录、版本说明和安装包链接都由这个市场源提供。", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                OutlinedTextField(address, { address = it }, modifier = Modifier.fillMaxWidth(), label = { Text("JSON 市场地址") }, placeholder = { Text("粘贴 HTTP / HTTPS 地址") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), minLines = 2, maxLines = 4, shape = themedShape(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("下载线路（可选）", style = MaterialTheme.typography.labelLarge)
                    Text("默认直接连接。需要加速时可选择市场提供的线路，或填写自己的前缀；该前缀同时用于目录和安装包。", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                Surface(onClick = { prefix = "" }, shape = themedShape(12.dp), border = BorderStroke(1.dp, if (prefix.isBlank()) colors.primary else colors.outlineVariant)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Public, null, Modifier.size(19.dp), tint = colors.primary)
                        Text("直连，不使用加速", Modifier.weight(1f).padding(start = 9.dp), style = MaterialTheme.typography.bodySmall)
                        if (prefix.isBlank()) Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = colors.primary)
                    }
                }
                state.catalog?.mirrors.orEmpty().forEach { mirror ->
                    Surface(onClick = { prefix = mirror.prefix }, shape = themedShape(12.dp), border = BorderStroke(1.dp, if (prefix == mirror.prefix) colors.primary else colors.outlineVariant)) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Speed, null, Modifier.size(19.dp), tint = colors.primary)
                            Text(mirror.name, Modifier.weight(1f).padding(start = 9.dp), style = MaterialTheme.typography.bodySmall)
                            if (prefix == mirror.prefix) Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = colors.primary)
                        }
                    }
                }
                OutlinedTextField(prefix, { prefix = it }, modifier = Modifier.fillMaxWidth(), label = { Text("自定义加速前缀") }, placeholder = { Text("留空使用直连") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), maxLines = 3, shape = themedShape(12.dp))
                Text("首次连接前也可手动填写加速前缀；连接成功后会显示市场提供的更多线路。", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(address.trim(), prefix.trim()) }, enabled = address.isNotBlank() && !state.busy) { Text("保存并连接") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
