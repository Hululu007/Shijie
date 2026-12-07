package com.github.tvbox.osc.mobile.plugins.manager

import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Process
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.plugins.PluginPackageInstaller
import com.github.tvbox.osc.mobile.ui.theme.themedShape
import java.util.Locale
import kotlinx.coroutines.launch

private class PluginSpec(val id: String, val description: String, val icon: ImageVector)
private class PluginGroup(val title: String, val plugins: List<PluginSpec>)
private val pluginGroups = listOf(
    PluginGroup("界面", listOf(PluginSpec("ui", "首页、设置与播放界面", Icons.Rounded.Dashboard))),
    PluginGroup("运行环境", listOf(
        PluginSpec("java", "运行 Jar 爬虫与 Java 扩展", Icons.Rounded.Coffee),
        PluginSpec("python", "运行 Python 脚本", Icons.Rounded.Terminal),
        PluginSpec("node", "运行 Node.js 扩展与服务", Icons.Rounded.Dns),
        PluginSpec("quickjs", "运行 JavaScript 爬虫", Icons.Rounded.Javascript),
    )),
    PluginGroup("播放引擎", listOf(
        PluginSpec("media3", "Exo / Media3 播放引擎", Icons.Rounded.PlayCircle),
        PluginSpec("ijk", "IJK 播放引擎", Icons.Rounded.Slideshow),
    )),
)
private val allPlugins = pluginGroups.flatMap { it.plugins }
private val managerFilters = listOf("全部", "已安装", "未安装", "需处理")

/** Kept for independently published UI plugins which call the original nine-argument entry point. */
@androidx.annotation.Keep
@Composable
internal fun PluginManagerScreen(
    state: PluginManagerState,
    canReturn: Boolean,
    onBack: () -> Unit,
    onChooseFile: () -> Unit,
    onDownload: (String) -> Unit,
    onCancel: () -> Unit,
    onRemove: (String) -> Unit,
    onDismissMessage: () -> Unit,
    onClose: () -> Unit,
) {
    val activity = LocalContext.current as? com.github.tvbox.osc.mobile.MainActivity
    if (activity != null) {
        activity.PluginToolsContent()
        return
    }
    PluginManagerScreen(state, canReturn, onBack, onChooseFile, onDownload, onCancel, onRemove, onDismissMessage, onClose,
        availableUpdates = emptyMap(), onOpenMarket = {})
}

/** A host-owned management surface, independent of the optional business UI. */
@Composable
internal fun PluginManagerScreen(
    state: PluginManagerState,
    canReturn: Boolean,
    onBack: () -> Unit,
    onChooseFile: () -> Unit,
    onDownload: (String) -> Unit,
    onCancel: () -> Unit,
    onRemove: (String) -> Unit,
    onDismissMessage: () -> Unit,
    onClose: () -> Unit,
    availableUpdates: Map<String, String>,
    onOpenMarket: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val processAbi = remember {
        (if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS).firstOrNull()
            ?: Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
    }
    val scope = rememberCoroutineScope()
    var filter by rememberSaveable { mutableStateOf("全部") }
    var manualExpanded by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var selfCheck by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val installedIds = state.installed.map { it.id }.toSet()
    val extensionIds = (state.installed.filter { it.extension }.map { it.id } + state.failures.keys.filter { id -> allPlugins.none { it.id == id } }).distinct().sorted()
    val groups = pluginGroups + if (extensionIds.isNotEmpty()) listOf(PluginGroup("扩展功能", extensionIds.map { id ->
        val installed = state.installed.firstOrNull { it.id == id }
        PluginSpec(id, installed?.description?.ifBlank { null } ?: "扩展插件", when (id) {
            "web", "webview", "webpages" -> Icons.Rounded.Language
            "ssh" -> Icons.Rounded.Terminal
            "zhuiju" -> Icons.Rounded.CalendarMonth
            else -> Icons.Rounded.Extension
        })
    })) else emptyList()
    val specs = groups.flatMap { it.plugins }
    val needsAttention = (state.failures.keys + availableUpdates.keys.filter { it != "host" }).toSet()
    fun matches(spec: PluginSpec): Boolean = when (filter) {
        "已安装" -> spec.id in installedIds
        "未安装" -> spec.id !in installedIds && spec.id !in state.failures
        "需处理" -> spec.id in needsAttention
        else -> true
    }
    val visibleGroups = groups.map { PluginGroup(it.title, it.plugins.filter(::matches)) }.filter { it.plugins.isNotEmpty() }
    val filterCounts = mapOf("全部" to specs.size, "已安装" to installedIds.size,
        "未安装" to specs.count { it.id !in installedIds && it.id !in state.failures }, "需处理" to specs.count { it.id in needsAttention })
    val inspect: () -> Unit = {
        if (!checking) {
            checking = true
            scope.launch {
                selfCheck = runCatching { RuntimeSelfCheck.collect(context) }.getOrElse { "自检失败：" + (it.message ?: it.javaClass.simpleName) }
                checking = false
            }
        }
    }
    BackHandler(onBack = onBack)

    Surface(Modifier.fillMaxSize(), color = colors.background) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            val landscape = maxWidth > maxHeight && maxWidth >= 600.dp
            val toolsWidth = (maxWidth * 0.31f).coerceIn(228.dp, 280.dp)
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().height(if (landscape) 60.dp else 76.dp).padding(start = if (canReturn) 4.dp else 20.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (canReturn) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", Modifier.size(23.dp)) }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("插件管理", fontSize = 23.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
                        Text("${state.hostVersionLabel} · $processAbi",
                            fontSize = 10.sp, lineHeight = 14.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = inspect, enabled = !checking, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        if (checking) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Rounded.FactCheck, null, Modifier.size(18.dp))
                        Text(if (checking) "自检中" else "自检", Modifier.padding(start = 5.dp), fontSize = 12.sp)
                    }
                }
                if (state.busy) ManagerOperation(state, onCancel, Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                ManagerNotices(state, onDismissMessage, onClose)
                if (landscape) {
                    Row(Modifier.weight(1f).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        Column(Modifier.width(toolsWidth).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                            ManagerSummary(state, availableUpdates.size, compact = false)
                            MarketEntry(availableUpdates.size, onOpenMarket)
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                managerFilters.forEach { item -> ManagerFilter(item, filterCounts[item] ?: 0, filter == item) { filter = item } }
                            }
                            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
                            ManualInstall(manualExpanded, { manualExpanded = !manualExpanded }, state.busy, onChooseFile, onDownload)
                        }
                        VerticalDivider(Modifier.fillMaxHeight(), color = colors.outlineVariant.copy(alpha = 0.4f))
                        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                            PluginGroups(visibleGroups, state, availableUpdates, onOpenMarket, onRemove = { removing = it })
                        }
                    }
                } else {
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            ManagerSummary(state, availableUpdates.size, compact = true)
                            MarketEntry(availableUpdates.size, onOpenMarket)
                        }
                        LazyRow(Modifier.fillMaxWidth().height(51.dp).padding(top = 6.dp), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                            items(managerFilters) { item ->
                                Box(Modifier.fillMaxHeight().clickable { filter = item }.padding(bottom = 6.dp)) {
                                    Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
                                        Text(item, fontSize = 12.sp, fontWeight = if (filter == item) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (filter == item) colors.primary else colors.onSurfaceVariant)
                                        Text((filterCounts[item] ?: 0).toString(), Modifier.padding(start = 5.dp), fontSize = 10.sp, color = colors.onSurfaceVariant)
                                    }
                                    if (filter == item) Box(Modifier.align(Alignment.BottomCenter).width(20.dp).height(3.dp).clip(CircleShape).background(colors.primary))
                                }
                            }
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = colors.outlineVariant.copy(alpha = 0.45f))
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            PluginGroups(visibleGroups, state, availableUpdates, onOpenMarket, onRemove = { removing = it })
                            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = colors.outlineVariant.copy(alpha = 0.5f))
                            ManualInstall(manualExpanded, { manualExpanded = !manualExpanded }, state.busy, onChooseFile, onDownload)
                            Spacer(Modifier.height(24.dp))
                        }
                    }
                }
            }
        }
    }
    selfCheck?.let { report ->
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        AlertDialog(onDismissRequest = { selfCheck = null }, title = { Text("运行自检") },
            text = { Text(report, Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall) },
            confirmButton = { TextButton(onClick = { clipboard.setPrimaryClip(android.content.ClipData.newPlainText("自检", report)); selfCheck = null }) { Text("复制并关闭") } },
            dismissButton = { TextButton(onClick = { selfCheck = null }) { Text("关闭") } })
    }
    removing?.let { id ->
        AlertDialog(onDismissRequest = { removing = null }, icon = { Icon(Icons.Rounded.DeleteOutline, null) }, title = { Text("移除${pluginTitle(id)}？") },
            text = { Text(if (id == "ui") "移除后将显示插件安装页，重新安装界面插件后可恢复主界面。" else "移除后相关功能将不可用，重新打开应用后生效。") },
            confirmButton = { TextButton(onClick = { removing = null; onRemove(id) }) { Text("移除", color = colors.error) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("取消") } })
    }
}

@Composable
private fun ManagerSummary(state: PluginManagerState, updates: Int, compact: Boolean) {
    val colors = MaterialTheme.colorScheme
    if (compact) Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (state.loading) "正在读取插件…" else "已安装 ${state.installed.size} 个插件", fontSize = 12.sp, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
        if (state.failures.isNotEmpty()) Text("${state.failures.size} 项需修复", fontSize = 11.sp, color = colors.error)
        else if (updates > 0) Text("$updates 项更新", fontSize = 11.sp, color = colors.primary)
    } else Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(if (state.loading) "正在读取插件…" else "已安装 ${state.installed.size} 个插件", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(if (state.failures.isNotEmpty()) "${state.failures.size} 项加载异常，可在右侧处理" else "管理已安装的能力，按需添加插件", fontSize = 11.sp, lineHeight = 16.sp, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun MarketEntry(updates: Int, onOpenMarket: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onOpenMarket, modifier = Modifier.fillMaxWidth(), shape = themedShape(13.dp), color = colors.primary.copy(alpha = 0.065f)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Storefront, null, Modifier.size(23.dp), tint = colors.primary)
            Column(Modifier.weight(1f).padding(start = 11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("插件市场", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(if (updates > 0) "$updates 项更新 · 浏览与选择版本" else "发现插件与本体 · 选择任意版本", fontSize = 10.sp, lineHeight = 15.sp, color = colors.onSurfaceVariant, maxLines = 2)
            }
            Icon(Icons.Rounded.ChevronRight, "打开插件市场", Modifier.size(20.dp), tint = colors.primary)
        }
    }
}

@Composable
private fun ManagerFilter(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = themedShape(10.dp), color = if (selected) colors.surfaceVariant else Color.Transparent) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, color = if (selected) colors.onSurface else colors.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(count.toString(), fontSize = 11.sp, color = if (selected) colors.primary else colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun PluginGroups(groups: List<PluginGroup>, state: PluginManagerState, updates: Map<String, String>, onOpenMarket: () -> Unit, onRemove: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    if (groups.isEmpty()) {
        Column(Modifier.fillMaxWidth().padding(vertical = 44.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Icon(Icons.Rounded.CheckCircleOutline, null, Modifier.size(32.dp), tint = colors.onSurfaceVariant)
            Text("此分类暂无插件", fontSize = 13.sp, color = colors.onSurfaceVariant)
        }
    }
    groups.forEach { group ->
        Row(Modifier.fillMaxWidth().padding(start = 9.dp, end = 9.dp, top = 19.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(group.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text("${group.plugins.size}", fontSize = 10.sp, color = colors.onSurfaceVariant)
        }
        group.plugins.forEachIndexed { index, spec ->
            ManagedPluginRow(spec, state.installed.firstOrNull { it.id == spec.id }, state.failures[spec.id], updates[spec.id], !state.busy, onOpenMarket, onRemove = { onRemove(spec.id) })
            if (index < group.plugins.lastIndex) HorizontalDivider(Modifier.padding(start = 58.dp, end = 9.dp), thickness = 0.5.dp, color = colors.outlineVariant.copy(alpha = 0.35f))
        }
    }
}

@Composable
private fun ManagedPluginRow(spec: PluginSpec, plugin: PluginPackageInstaller.InstalledPlugin?, failure: String?, availableVersion: String?, enabled: Boolean, onOpenMarket: () -> Unit, onRemove: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tint = when {
        failure != null -> colors.error
        spec.id in setOf("media3", "ijk") -> Color(0xFF258B98)
        spec.id == "node" -> Color(0xFF548B67)
        spec.id in setOf("java", "python", "quickjs") -> Color(0xFFA47D35)
        spec.id == "ui" -> colors.primary
        else -> Color(0xFF6C8797)
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 83.dp).padding(start = 8.dp, end = 2.dp, top = 11.dp, bottom = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(themedShape(11.dp)).background(tint.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) { Icon(spec.icon, null, Modifier.size(21.dp), tint = tint) }
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(pluginTitle(spec.id), fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (plugin != null) Text("v${plugin.version}", Modifier.padding(start = 7.dp), fontSize = 10.sp, color = colors.onSurfaceVariant, maxLines = 1)
            }
            Text(failure ?: spec.description, fontSize = 11.sp, lineHeight = 16.sp, color = if (failure != null) colors.error else colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if ((plugin != null || failure != null) && availableVersion != null) {
                Text("可更新至 v$availableVersion  ›", color = colors.primary, fontSize = 11.sp,
                    modifier = Modifier.clip(themedShape(5.dp)).clickable(enabled = enabled, onClick = onOpenMarket).padding(vertical = 4.dp))
            }
        }
        if (plugin == null && failure == null) TextButton(onClick = onOpenMarket, enabled = enabled, contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.height(34.dp)) { Text("去安装", fontSize = 11.sp) }
        else {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (failure != null) "加载异常" else "已安装", fontSize = 10.sp, color = if (failure != null) colors.error else colors.onSurfaceVariant, modifier = Modifier.padding(end = 8.dp))
                IconButton(onClick = onRemove, enabled = enabled, modifier = Modifier.size(34.dp)) { Icon(Icons.Rounded.DeleteOutline, "移除${pluginTitle(spec.id)}", Modifier.size(19.dp), tint = colors.onSurfaceVariant) }
            }
        }
    }
}

@Composable
private fun ManualInstall(expanded: Boolean, onToggle: () -> Unit, busy: Boolean, onChooseFile: () -> Unit, onDownload: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    var address by rememberSaveable { mutableStateOf("") }
    val start: () -> Unit = { if (address.isNotBlank() && !busy) { keyboard?.hide(); onDownload(address.trim()) } }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 7.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.FolderOpen, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            Column(Modifier.weight(1f).padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("手动安装", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text("本地文件或在线直链", fontSize = 10.sp, color = colors.onSurfaceVariant)
            }
            Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (expanded) "收起手动安装" else "展开手动安装", Modifier.size(19.dp), tint = colors.onSurfaceVariant)
        }
        AnimatedVisibility(expanded) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onChooseFile, enabled = !busy, modifier = Modifier.fillMaxWidth().height(40.dp), shape = themedShape(10.dp), contentPadding = PaddingValues(horizontal = 12.dp)) {
                    Icon(Icons.Rounded.FolderOpen, null, Modifier.size(17.dp)); Text("选择本地插件", Modifier.padding(start = 7.dp), fontSize = 12.sp)
                }
                OutlinedTextField(address, { address = it }, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("HTTP / HTTPS 下载直链", fontSize = 11.sp) }, singleLine = true, enabled = !busy,
                    shape = themedShape(10.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { start() }), textStyle = MaterialTheme.typography.bodySmall,
                    trailingIcon = { IconButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.let { address = it.trim() }
                    }, enabled = !busy, modifier = Modifier.size(34.dp)) { Icon(Icons.Rounded.ContentPaste, "粘贴链接", Modifier.size(17.dp)) } })
                TextButton(onClick = start, enabled = address.isNotBlank() && !busy, modifier = Modifier.align(Alignment.End).height(34.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(Icons.Rounded.Download, null, Modifier.size(17.dp)); Text("下载安装", Modifier.padding(start = 6.dp), fontSize = 12.sp)
                }
                Text("支持 .koreplugin 文件，本地文件可多选。", fontSize = 10.sp, lineHeight = 15.sp, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ManagerNotices(state: PluginManagerState, onDismiss: () -> Unit, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    if (state.message != null) Surface(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), shape = themedShape(11.dp), color = if (state.error) colors.errorContainer else colors.surfaceVariant) {
        Row(Modifier.padding(start = 12.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (state.error) Icons.Rounded.ErrorOutline else Icons.Rounded.Info, null, Modifier.size(18.dp), tint = if (state.error) colors.onErrorContainer else colors.onSurfaceVariant)
            Text(state.message, Modifier.weight(1f).heightIn(max = 85.dp).verticalScroll(rememberScrollState()).padding(horizontal = 9.dp, vertical = 11.dp), fontSize = 11.sp, lineHeight = 16.sp,
                color = if (state.error) colors.onErrorContainer else colors.onSurface)
            IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) { Icon(Icons.Rounded.Close, "关闭提示", Modifier.size(17.dp)) }
        }
    }
    if (state.restartRequired) Row(Modifier.fillMaxWidth().padding(start = 21.dp, end = 14.dp, top = 2.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.RestartAlt, null, Modifier.size(17.dp), tint = colors.primary)
        Text("插件变更将在重新打开应用后生效", Modifier.weight(1f).padding(start = 7.dp), fontSize = 10.sp, color = colors.onSurfaceVariant)
        TextButton(onClick = onClose, contentPadding = PaddingValues(horizontal = 7.dp), modifier = Modifier.height(32.dp)) { Text("关闭应用", fontSize = 11.sp) }
    }
}

@Composable
private fun ManagerOperation(state: PluginManagerState, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val progress = state.progress
    val fraction = progress?.total?.takeIf { it > 0 }?.let { (progress.received.toFloat() / it).coerceIn(0f, 1f) }
        ?.takeIf { state.operation == PluginOperation.DOWNLOADING || state.operation == PluginOperation.INSTALLING }
    val (icon, label) = when (state.operation) {
        PluginOperation.DOWNLOADING -> Icons.Rounded.CloudDownload to (if (progress == null) "正在连接下载…" else "正在下载插件")
        PluginOperation.INSTALLING -> Icons.Rounded.VerifiedUser to (progress?.total?.takeIf { it > 1 }?.let { "正在校验并安装 ${progress.received} / $it" } ?: "正在校验并安装…")
        else -> Icons.Rounded.DeleteOutline to "正在移除插件…"
    }
    Surface(modifier.fillMaxWidth(), shape = themedShape(12.dp), color = colors.surfaceVariant.copy(alpha = 0.7f)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(21.dp), tint = colors.primary)
                Column(Modifier.weight(1f).padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    if (progress != null && state.operation == PluginOperation.DOWNLOADING) Text(formatPluginBytes(progress.received) + (progress.total?.let { " / ${formatPluginBytes(it)}" } ?: ""), fontSize = 10.sp, color = colors.onSurfaceVariant)
                }
                if (state.operation == PluginOperation.DOWNLOADING) TextButton(onClick = onCancel, modifier = Modifier.height(32.dp), contentPadding = PaddingValues(horizontal = 7.dp)) { Text("取消下载", fontSize = 11.sp) }
                if (fraction != null && state.operation == PluginOperation.DOWNLOADING) Text("${(fraction * 100).toInt()}%", fontSize = 10.sp, color = colors.primary)
            }
            if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp), gapSize = 0.dp)
            else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(3.dp), gapSize = 0.dp, drawStopIndicator = {})
        }
    }
}

private fun formatPluginBytes(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024))
    bytes >= 1024 -> String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}
