package com.github.tvbox.osc.mobile.plugins.manager

import android.content.ClipboardManager
import android.content.Context
import android.os.Process
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.theme.themedShape
import com.github.tvbox.osc.mobile.security.ReleaseIntegrity
import java.util.Locale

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
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    var address by rememberSaveable { mutableStateOf("") }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    val resultIntoView = remember { BringIntoViewRequester() }
    val startDownload = { keyboard?.hide(); onDownload(address.trim()) }
    LaunchedEffect(state.message, state.restartRequired) {
        if (state.message != null) resultIntoView.bringIntoView()
    }
    BackHandler(onBack = onBack)

    Surface(Modifier.fillMaxSize(), color = scheme.background) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 720.dp).fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (canReturn) {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回应用") }
                    }
                    Text("插件管理", fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 12.dp))
                }
                ManagerCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Surface(shape = themedShape(14.dp), color = scheme.primaryContainer) {
                            Icon(Icons.Rounded.Extension, null, Modifier.padding(14.dp).size(28.dp), tint = scheme.onPrimaryContainer)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("按需安装，自由组合", style = MaterialTheme.typography.titleMedium)
                            Text("本体 v${ReleaseIntegrity.releaseVersion()}", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                            Text(
                                if (state.loading) "正在读取插件…" else "已安装 ${state.installed.size} 个插件",
                                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Surface(shape = themedShape(8.dp), color = scheme.surfaceVariant) {
                        Text(
                            if (Process.is64Bit()) "当前设备  ·  arm64-v8a / 64 位" else "当前设备  ·  armeabi-v7a / 32 位",
                            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("首次使用请安装界面插件；运行环境与播放器由你选择。", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }

                SectionTitle("安装插件")
                ManagerCard {
                    Text("从链接下载", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = address, onValueChange = { address = it },
                        modifier = Modifier.fillMaxWidth(), enabled = !state.busy,
                        label = { Text("插件下载链接") },
                        placeholder = { Text("https://…/plugin.koreplugin") },
                        minLines = 1, maxLines = 3, shape = themedShape(12.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (!state.busy && address.isNotBlank()) startDownload() }),
                        trailingIcon = {
                            IconButton(
                                enabled = !state.busy,
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
                                        ?.coerceToText(context)?.toString()?.let { address = it.trim() }
                                },
                            ) { Icon(Icons.Rounded.ContentPaste, "粘贴链接") }
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = startDownload, enabled = !state.busy && address.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = themedShape(12.dp),
                    ) {
                        Icon(Icons.Rounded.Download, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("下载并安装")
                    }
                    if (state.busy) {
                        Spacer(Modifier.height(16.dp))
                        val progress = state.progress
                        val fraction = progress?.total?.takeIf { it > 0 }?.let { progress.received.toFloat() / it }
                        if (fraction != null && state.operation == PluginOperation.DOWNLOADING) {
                            LinearProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                when (state.operation) {
                                    PluginOperation.DOWNLOADING -> progress?.let {
                                        "正在下载  ${formatPluginBytes(it.received)}" +
                                            (it.total?.let { total -> " / ${formatPluginBytes(total)}" } ?: "")
                                    } ?: "正在连接…"
                                    PluginOperation.INSTALLING -> "正在校验并安装…"
                                    else -> "正在移除插件…"
                                },
                                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f).padding(top = 10.dp),
                            )
                            if (state.operation == PluginOperation.DOWNLOADING) TextButton(onClick = onCancel) { Text("取消下载") }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.6f))
                    Spacer(Modifier.height(14.dp))
                    OutlinedButton(
                        onClick = onChooseFile, enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = themedShape(12.dp),
                    ) {
                        Icon(Icons.Rounded.FolderOpen, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("从本地文件安装")
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("支持 HTTP / HTTPS 直链和 .koreplugin 文件；选择适合设备位数的版本，兼容插件会在本体更新后保留使用。", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }

                if (state.message != null || state.restartRequired) {
                Column(
                    Modifier.fillMaxWidth().bringIntoViewRequester(resultIntoView),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                state.message?.let { message ->
                    Surface(
                        shape = themedShape(14.dp),
                        color = if (state.error) scheme.errorContainer else scheme.primaryContainer,
                    ) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            val tint = if (state.error) scheme.onErrorContainer else scheme.onPrimaryContainer
                            Icon(if (state.error) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle, null, tint = tint, modifier = Modifier.size(20.dp))
                            Text(message, style = MaterialTheme.typography.bodyMedium, color = tint)
                        }
                    }
                }
                if (state.restartRequired) {
                    ManagerCard {
                        Text("重新打开后生效", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text("插件已变更，关闭应用后重新打开，即可加载你的新组合。", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = onClose, enabled = !state.busy, shape = themedShape(12.dp)) { Text("关闭应用") }
                    }
                }
                }
                }

                SectionTitle("插件列表")
                Surface(shape = themedShape(16.dp), color = scheme.surfaceContainer, border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.6f))) {
                    Column {
                        pluginDescriptions.forEachIndexed { index, (id, description) ->
                            val plugin = state.installed.firstOrNull { it.id == id }
                            val failure = state.failures[id]
                            Row(
                                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 16.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Surface(shape = themedShape(9.dp), color = scheme.primaryContainer) {
                                    Icon(pluginIcon(id), null, Modifier.padding(9.dp).size(20.dp), tint = scheme.onPrimaryContainer)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(pluginTitle(id), style = MaterialTheme.typography.titleMedium)
                                    Text(failure ?: description, style = MaterialTheme.typography.bodySmall, color = if (failure != null) scheme.error else scheme.onSurfaceVariant)
                                    if (plugin != null) Text("${plugin.abi} · v${plugin.version}", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                                }
                                if (plugin != null || failure != null) {
                                    IconButton(enabled = !state.busy, onClick = { removing = id }) {
                                        Icon(Icons.Rounded.DeleteOutline, "移除${pluginTitle(id)}", tint = scheme.onSurfaceVariant)
                                    }
                                } else {
                                    Text("未安装", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, modifier = Modifier.padding(end = 8.dp))
                                }
                            }
                            if (index < pluginDescriptions.lastIndex) HorizontalDivider(Modifier.padding(start = 68.dp), color = scheme.outlineVariant.copy(alpha = 0.5f), thickness = 0.5.dp)
                        }
                    }
                }
                Text("安装和移除均由你决定，应用不会自动补装插件。", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            }
        }
    }

    removing?.let { id ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("移除${pluginTitle(id)}？") },
            text = { Text(if (id == "ui") "移除后将显示插件安装页，重新安装界面插件后可恢复主界面。" else "移除后相关功能将不可用，重新打开应用后生效。") },
            confirmButton = { TextButton(onClick = { removing = null; onRemove(id) }) { Text("移除", color = scheme.error) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun ManagerCard(content: @Composable ColumnScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = themedShape(16.dp), color = scheme.surfaceContainer, border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.6f))) {
        Column(Modifier.fillMaxWidth().padding(16.dp), content = content)
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
}

private val pluginDescriptions = listOf(
    "ui" to "首页、设置与播放界面",
    "java" to "运行 Jar 爬虫与 Java 扩展",
    "python" to "运行 Python 脚本",
    "node" to "运行 Node.js 扩展与服务",
    "quickjs" to "运行 JavaScript 爬虫",
    "media3" to "Exo / Media3 播放引擎",
    "ijk" to "IJK 播放引擎",
)

private fun pluginIcon(id: String): ImageVector = when (id) {
    "ui" -> Icons.Rounded.Dashboard
    "java", "python", "quickjs" -> Icons.Rounded.Code
    "node" -> Icons.Rounded.Dns
    else -> Icons.Rounded.PlayCircle
}

private fun formatPluginBytes(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024))
    bytes >= 1024 -> String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}
