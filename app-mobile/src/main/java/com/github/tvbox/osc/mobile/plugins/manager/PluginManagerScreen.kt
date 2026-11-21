package com.github.tvbox.osc.mobile.plugins.manager

import android.content.ClipboardManager
import android.content.Context
import android.os.Process
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.security.ReleaseIntegrity
import com.github.tvbox.osc.mobile.ui.theme.themedShape
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class PluginStatus { INSTALLED, FAILED, MISSING }

private class PluginSpec(val id: String, val description: String, val icon: ImageVector)

private class PluginGroup(val title: String, val hint: String, val plugins: List<PluginSpec>)

private val pluginGroups = listOf(
    PluginGroup("界面", "首次使用必须安装", listOf(
        PluginSpec("ui", "首页、设置与播放界面", Icons.Rounded.Dashboard),
    )),
    PluginGroup("运行环境", "按你使用的数据源选装", listOf(
        PluginSpec("java", "运行 Jar 爬虫与 Java 扩展", Icons.Rounded.Coffee),
        PluginSpec("python", "运行 Python 脚本", Icons.Rounded.Terminal),
        PluginSpec("node", "运行 Node.js 扩展与服务", Icons.Rounded.Dns),
        PluginSpec("quickjs", "运行 JavaScript 爬虫", Icons.Rounded.Javascript),
    )),
    PluginGroup("播放引擎", "至少装一个才能播放", listOf(
        PluginSpec("media3", "Exo / Media3 播放引擎", Icons.Rounded.PlayCircle),
        PluginSpec("ijk", "IJK 播放引擎", Icons.Rounded.Slideshow),
    )),
)

private val allPlugins = pluginGroups.flatMap { it.plugins }

/** Host-owned setup screen: no dependency on an installed UI or execution runtime. */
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
    val scheme = MaterialTheme.colorScheme
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var highlighted by remember { mutableStateOf<String?>(null) }
    var selfCheck by remember { mutableStateOf<String?>(null) }
    var selfCheckRunning by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    BackHandler(onBack = onBack)
    LaunchedEffect(highlighted) {
        if (highlighted != null) {
            delay(1600)
            highlighted = null
        }
    }

    val statusOf: (String) -> PluginStatus = { id ->
        when {
            state.failures.containsKey(id) -> PluginStatus.FAILED
            state.installed.any { it.id == id } -> PluginStatus.INSTALLED
            else -> PluginStatus.MISSING
        }
    }
    val pluginList: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
            pluginGroups.forEach { group ->
                PluginGroupCard(group, state, statusOf, highlighted, onRemove = { removing = it })
            }
            // 扩展插件不在本体清单里：有装才列出，名字和说明来自插件自己的签名清单
            val extensionIds = (state.installed.filter { it.extension }.map { it.id } +
                state.failures.keys.filter { id -> allPlugins.none { it.id == id } }).distinct().sorted()
            if (extensionIds.isNotEmpty()) {
                val extensionGroup = PluginGroup("扩展功能", "装上后对应入口才会出现", extensionIds.map { id ->
                    val installed = state.installed.firstOrNull { it.id == id }
                    PluginSpec(id, installed?.description?.ifBlank { null } ?: "扩展插件", Icons.Rounded.Extension)
                })
                PluginGroupCard(extensionGroup, state, statusOf, highlighted, onRemove = { removing = it })
            }
            Text(
                "安装和移除均由你决定，应用不会自动补装插件。",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
    val tools: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OverviewCard(state, statusOf, onSlot = { highlighted = if (highlighted == it) null else it })
            ResultBanners(state, onDismissMessage, onClose)
            InstallCard(state, onChooseFile, onDownload, onCancel)
        }
    }

    Surface(Modifier.fillMaxSize(), color = scheme.background) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            val split = maxWidth > maxHeight && maxWidth >= 560.dp
            val toolsWidth = (maxWidth * 0.42f).coerceIn(300.dp, 440.dp)
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().height(60.dp).padding(start = if (canReturn) 4.dp else 20.dp, end = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (canReturn) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") }
                    Text("插件管理", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    TextButton(
                        onClick = {
                            if (selfCheckRunning) return@TextButton
                            selfCheckRunning = true
                            scope.launch {
                                selfCheck = runCatching { RuntimeSelfCheck.collect(context) }
                                    .getOrElse { "自检失败：" + (it.message ?: it.javaClass.simpleName) }
                                selfCheckRunning = false
                            }
                        },
                        enabled = !selfCheckRunning,
                    ) { Text(if (selfCheckRunning) "自检中…" else "自检", fontSize = 14.sp) }
                    Text(
                        if (Process.is64Bit()) "arm64-v8a" else "armeabi-v7a",
                        style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant,
                        modifier = Modifier.clip(CircleShape).background(scheme.surfaceVariant).padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
                if (split) {
                    Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        tools(
                            Modifier.width(toolsWidth).fillMaxHeight()
                                .verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
                        )
                        pluginList(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 24.dp))
                    }
                } else {
                    Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                            .wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 640.dp)
                            .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(24.dp),
                    ) {
                        tools(Modifier.fillMaxWidth())
                        pluginList(Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }

    selfCheck?.let { report ->
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        AlertDialog(
            onDismissRequest = { selfCheck = null },
            title = { Text("运行自检") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(report, style = MaterialTheme.typography.bodySmall, color = scheme.onSurface)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("自检", report))
                    selfCheck = null
                }) { Text("复制并关闭") }
            },
            dismissButton = { TextButton(onClick = { selfCheck = null }) { Text("关闭") } },
        )
    }

    removing?.let { id ->
        AlertDialog(
            onDismissRequest = { removing = null },
            icon = { Icon(Icons.Rounded.DeleteOutline, null) },
            title = { Text("移除${pluginTitle(id)}？") },
            text = { Text(if (id == "ui") "移除后将显示插件安装页，重新安装界面插件后可恢复主界面。" else "移除后相关功能将不可用，重新打开应用后生效。") },
            confirmButton = { TextButton(onClick = { removing = null; onRemove(id) }) { Text("移除", color = scheme.error) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("取消") } },
        )
    }
}

/** The host plus one slot per plugin; filled slots are what the next launch will load. */
@Composable
private fun OverviewCard(state: PluginManagerState, statusOf: (String) -> PluginStatus, onSlot: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val installedCount = allPlugins.count { statusOf(it.id) == PluginStatus.INSTALLED }
    val needsUi = !state.loading && statusOf("ui") != PluginStatus.INSTALLED
    val noPlayer = !state.loading && listOf("media3", "ijk").none { statusOf(it) == PluginStatus.INSTALLED }
    Surface(shape = themedShape(20.dp), color = scheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("本体 v${ReleaseIntegrity.releaseVersion()}", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (state.loading) "正在读取插件…" else "已装配 $installedCount / ${allPlugins.size} 个插件",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                CompositionRing(installedCount.toFloat() / allPlugins.size, Modifier.size(44.dp))
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                allPlugins.forEach { spec ->
                    PluginSlot(spec, statusOf(spec.id), Modifier.weight(1f)) { onSlot(spec.id) }
                }
            }
            if (needsUi || noPlayer) {
                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier.fillMaxWidth().clip(themedShape(12.dp)).background(scheme.primary.copy(alpha = 0.10f)).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Bolt, null, Modifier.size(18.dp), tint = scheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (needsUi) "先安装界面插件，再按需添加运行环境和播放引擎。" else "还没有播放引擎，至少安装 Exo 或 IJK 其中之一。",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompositionRing(fraction: Float, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val animated by animateFloatAsState(fraction, spring(stiffness = 120f), label = "ring")
    Box(modifier, contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            progress = { animated }, modifier = Modifier.fillMaxSize(), strokeWidth = 4.dp,
            trackColor = scheme.surfaceVariant, gapSize = 0.dp,
        )
        Icon(Icons.Rounded.Extension, null, Modifier.size(18.dp), tint = scheme.primary)
    }
}

@Composable
private fun PluginSlot(spec: PluginSpec, status: PluginStatus, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val fill by animateColorAsState(
        when (status) {
            PluginStatus.INSTALLED -> scheme.primary
            PluginStatus.FAILED -> scheme.errorContainer
            PluginStatus.MISSING -> Color.Transparent
        }, label = "slot-fill",
    )
    val tint = when (status) {
        PluginStatus.INSTALLED -> scheme.onPrimary
        PluginStatus.FAILED -> scheme.onErrorContainer
        PluginStatus.MISSING -> scheme.outline
    }
    val lift by animateFloatAsState(if (status == PluginStatus.INSTALLED) 1f else 0.92f, spring(dampingRatio = 0.5f), label = "slot-lift")
    Box(
        modifier.aspectRatio(1f).graphicsLayer { scaleX = lift; scaleY = lift }
            .clip(themedShape(12.dp)).background(fill)
            .then(if (status == PluginStatus.MISSING) Modifier.border(1.dp, scheme.outlineVariant, themedShape(12.dp)) else Modifier)
            .clickable(onClickLabel = pluginTitle(spec.id), onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(spec.icon, pluginTitle(spec.id), Modifier.fillMaxSize(0.5f), tint = tint)
    }
}

@Composable
private fun ResultBanners(state: PluginManagerState, onDismiss: () -> Unit, onClose: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    // Keep the last message while the banner animates out after it is cleared.
    val shown = remember { LastMessage() }
    state.message?.let { shown.text = it; shown.error = state.error }
    val message = shown.text
    val error = shown.error
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AnimatedVisibility(state.message != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            val container = if (error) scheme.errorContainer else scheme.primaryContainer
            val content = if (error) scheme.onErrorContainer else scheme.onPrimaryContainer
            Row(
                Modifier.fillMaxWidth().clip(themedShape(14.dp)).background(container).padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (error) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle, null, Modifier.size(20.dp), tint = content)
                Spacer(Modifier.width(10.dp))
                Text(message, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = content)
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "关闭提示", Modifier.size(18.dp), tint = content) }
            }
        }
        AnimatedVisibility(state.restartRequired, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Surface(shape = themedShape(14.dp), color = scheme.surfaceContainer, border = BorderStroke(1.dp, scheme.primary.copy(alpha = 0.4f))) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.RestartAlt, null, Modifier.size(22.dp), tint = scheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("重新打开后生效", style = MaterialTheme.typography.titleSmall)
                        Text("关闭应用后再打开，即可加载新的插件组合。", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(onClick = onClose, enabled = !state.busy, shape = themedShape(12.dp)) { Text("关闭应用") }
                }
            }
        }
    }
}

private class LastMessage(var text: String = "", var error: Boolean = false)

@Composable
private fun InstallCard(
    state: PluginManagerState,
    onChooseFile: () -> Unit,
    onDownload: (String) -> Unit,
    onCancel: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    var address by rememberSaveable { mutableStateOf("") }
    val startDownload = { keyboard?.hide(); onDownload(address.trim()) }
    val paste: () -> Unit = {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.let { address = it.trim() }
    }
    Surface(shape = themedShape(20.dp), color = scheme.surfaceContainer) {
        AnimatedContent(state.busy, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "install-card") { busy ->
            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                Text("安装插件", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(14.dp))
                if (busy) {
                    OperationProgress(state, onCancel)
                } else {
                    OutlinedTextField(
                        value = address, onValueChange = { address = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("粘贴插件下载链接", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.Rounded.Link, null) },
                        trailingIcon = {
                            if (address.isEmpty()) IconButton(onClick = paste) { Icon(Icons.Rounded.ContentPaste, "粘贴链接") }
                            else IconButton(onClick = { address = "" }) { Icon(Icons.Rounded.Close, "清除链接") }
                        },
                        singleLine = true, shape = themedShape(14.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { if (address.isNotBlank()) startDownload() }),
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = onChooseFile, modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = themedShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                        ) {
                            Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("本地文件", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Button(
                            onClick = startDownload, enabled = address.isNotBlank(),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = themedShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                        ) {
                            Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("下载安装", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "支持 HTTP / HTTPS 直链和 .koreplugin 文件，本地文件可一次多选。请选择与设备位数一致的版本，兼容的插件在本体更新后继续可用。",
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.OperationProgress(state: PluginManagerState, onCancel: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val progress = state.progress
    // Downloads report bytes; batch installs report packages done out of the total.
    val fraction = progress?.total?.takeIf { it > 0 }?.let { (progress.received.toFloat() / it).coerceIn(0f, 1f) }
        ?.takeIf { state.operation == PluginOperation.DOWNLOADING || state.operation == PluginOperation.INSTALLING }
    val animated by animateFloatAsState(fraction ?: 0f, label = "download")
    val (icon, title) = when (state.operation) {
        PluginOperation.DOWNLOADING -> Icons.Rounded.CloudDownload to (if (progress == null) "正在连接…" else "正在下载")
        PluginOperation.INSTALLING -> Icons.Rounded.VerifiedUser to
            (progress?.total?.takeIf { it > 1 }?.let { "正在校验并安装 ${progress.received} / $it" } ?: "正在校验并安装…")
        else -> Icons.Rounded.DeleteOutline to "正在移除插件…"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(themedShape(14.dp)).background(scheme.primary.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = scheme.primary)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                if (fraction != null && state.operation == PluginOperation.DOWNLOADING) {
                    Text("${(fraction * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = scheme.primary)
                }
            }
            if (state.operation == PluginOperation.DOWNLOADING && progress != null) {
                Text(
                    formatPluginBytes(progress.received) + (progress.total?.let { " / ${formatPluginBytes(it)}" } ?: ""),
                    style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant,
                )
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    if (fraction != null) {
        LinearProgressIndicator(
            progress = { animated }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
            trackColor = scheme.surfaceVariant, gapSize = 0.dp, drawStopIndicator = {},
        )
    } else {
        LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape), trackColor = scheme.surfaceVariant, gapSize = 0.dp)
    }
    if (state.operation == PluginOperation.DOWNLOADING) {
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.End)) { Text("取消下载") }
    }
}

@Composable
private fun PluginGroupCard(
    group: PluginGroup,
    state: PluginManagerState,
    statusOf: (String) -> PluginStatus,
    highlighted: String?,
    onRemove: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column {
        Row(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(group.title, style = MaterialTheme.typography.labelMedium, color = scheme.onSurface)
            Spacer(Modifier.width(8.dp))
            Text(group.hint, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            val count = group.plugins.count { statusOf(it.id) == PluginStatus.INSTALLED }
            Text("$count / ${group.plugins.size}", style = MaterialTheme.typography.labelSmall, color = scheme.outline)
        }
        Surface(shape = themedShape(18.dp), color = scheme.surfaceContainer) {
            Column(Modifier.padding(vertical = 4.dp)) {
                group.plugins.forEachIndexed { index, spec ->
                    PluginRow(
                        spec, statusOf(spec.id), state.installed.firstOrNull { it.id == spec.id }, state.failures[spec.id],
                        highlighted = highlighted == spec.id, enabled = !state.busy, onRemove = { onRemove(spec.id) },
                    )
                    if (index < group.plugins.lastIndex) {
                        HorizontalDivider(Modifier.padding(start = 70.dp, end = 16.dp), color = scheme.outlineVariant.copy(alpha = 0.5f), thickness = 0.5.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginRow(
    spec: PluginSpec,
    status: PluginStatus,
    plugin: com.github.tvbox.osc.mobile.plugins.PluginPackageInstaller.InstalledPlugin?,
    failure: String?,
    highlighted: Boolean,
    enabled: Boolean,
    onRemove: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val glow by animateColorAsState(if (highlighted) scheme.primary.copy(alpha = 0.10f) else Color.Transparent, label = "row-glow")
    val tileColor = when (status) {
        PluginStatus.INSTALLED -> scheme.primary
        PluginStatus.FAILED -> scheme.error
        PluginStatus.MISSING -> scheme.onSurfaceVariant
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp).clip(themedShape(14.dp)).background(glow)
            .padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(42.dp).clip(themedShape(13.dp)).background(tileColor.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(spec.icon, null, Modifier.size(22.dp), tint = tileColor)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    pluginTitle(spec.id),
                    Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (plugin != null) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "v${plugin.version}",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                failure ?: spec.description, style = MaterialTheme.typography.bodySmall,
                color = if (failure != null) scheme.error else scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        when (status) {
            PluginStatus.MISSING -> StatusPill("未安装", scheme.onSurfaceVariant, Modifier.padding(end = 10.dp))
            else -> {
                StatusPill(if (status == PluginStatus.FAILED) "加载失败" else "已安装", tileColor)
                IconButton(enabled = enabled, onClick = onRemove) {
                    Icon(Icons.Rounded.DeleteOutline, "移除${pluginTitle(spec.id)}", tint = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun StatusPill(label: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        label, modifier.clip(CircleShape).background(color.copy(alpha = 0.10f)).padding(horizontal = 8.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1,
    )
}

private fun formatPluginBytes(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024))
    bytes >= 1024 -> String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}
