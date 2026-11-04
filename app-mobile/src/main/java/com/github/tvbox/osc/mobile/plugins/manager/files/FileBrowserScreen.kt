package com.github.tvbox.osc.mobile.plugins.manager.files

import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.theme.themedShape
import java.util.Date

@Composable
internal fun FileBrowserScreen(
    state: FileBrowserState,
    onChooseFolder: () -> Unit,
    onUp: () -> Unit,
    onRefresh: () -> Unit,
    onOpen: (BrowserFile) -> Unit,
    onCreateFolder: (String) -> Unit,
    onOpenExtensions: () -> Unit,
    onExit: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var folderName by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable(state.folder?.toString()) { mutableStateOf("") }
    val visibleFiles = remember(state.files, query) { state.files.filter { it.name.contains(query, ignoreCase = true) } }
    BackHandler { if (state.depth > 0) onUp() else onExit() }

    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxSize().padding(horizontal = 20.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("文件管理", fontSize = 30.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f).combinedClickable(onClick = {}, onLongClick = onOpenExtensions).padding(vertical = 12.dp))
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "更多选项") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("选择文件夹") }, onClick = { menu = false; onChooseFolder() }, leadingIcon = { Icon(Icons.Rounded.FolderOpen, null) })
                            DropdownMenuItem(text = { Text("刷新") }, enabled = state.folder != null && !state.loading,
                                onClick = { menu = false; onRefresh() }, leadingIcon = { Icon(Icons.Rounded.Refresh, null) })
                            DropdownMenuItem(text = { Text("新建文件夹") }, enabled = state.canCreate && !state.loading,
                                onClick = { menu = false; creating = true }, leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, null) })
                        }
                    }
                }
                if (state.folder == null) {
                    Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(shape = themedShape(24.dp), color = colors.primaryContainer) {
                            Icon(Icons.Rounded.FolderOpen, null, Modifier.padding(24.dp).size(48.dp), tint = colors.onPrimaryContainer)
                        }
                        Spacer(Modifier.height(24.dp))
                        Text("浏览本地文件", style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.height(10.dp))
                        Text("选择一个文件夹，查看其中的文件和目录。", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        Spacer(Modifier.height(24.dp))
                        Button(onClick = onChooseFolder, shape = themedShape(12.dp), modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Rounded.FolderOpen, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("选择文件夹")
                        }
                        state.message?.let { Text(it, Modifier.padding(top = 16.dp), color = colors.error) }
                    }
                } else {
                    Surface(shape = themedShape(16.dp), color = colors.surfaceContainer) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (state.depth > 0) IconButton(onClick = onUp) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "上一级") }
                            else Icon(Icons.Rounded.Storage, null, Modifier.padding(12.dp), tint = colors.primary)
                            Column(Modifier.weight(1f)) {
                                Text(state.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (state.loading) "正在读取…" else "${state.files.count { it.directory }} 个文件夹 · ${state.files.count { !it.directory }} 个文件",
                                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                            IconButton(onClick = onChooseFolder) { Icon(Icons.Rounded.FolderOpen, "切换文件夹") }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                        placeholder = { Text("搜索当前文件夹") }, leadingIcon = { Icon(Icons.Rounded.Search, null) }, shape = themedShape(12.dp))
                    Spacer(Modifier.height(12.dp))
                    if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    state.message?.let {
                        Text(it, Modifier.padding(vertical = 12.dp), color = colors.error, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (!state.loading && visibleFiles.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(if (query.isNotBlank()) "没有找到匹配的文件" else "文件夹为空", color = colors.onSurfaceVariant)
                        }
                    } else {
                        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                            items(visibleFiles, key = { it.uri.toString() }) { file ->
                                ListItem(
                                    headlineContent = { Text(file.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                    supportingContent = {
                                        Text(listOfNotNull(if (file.directory) "文件夹" else Formatter.formatFileSize(context, file.size),
                                            file.modified.takeIf { it > 0 }?.let { DateFormat.format("yyyy/MM/dd HH:mm", Date(it)).toString() }).joinToString(" · "))
                                    },
                                    leadingContent = {
                                        Icon(if (file.directory) Icons.Rounded.Folder else Icons.AutoMirrored.Rounded.InsertDriveFile, null,
                                            tint = if (file.directory) colors.primary else colors.onSurfaceVariant)
                                    },
                                    colors = ListItemDefaults.colors(containerColor = colors.background),
                                    modifier = Modifier.combinedClickable(onClick = { onOpen(file) }, onLongClick = null),
                                )
                                HorizontalDivider(color = colors.outlineVariant.copy(alpha = .4f), thickness = .5.dp)
                            }
                        }
                    }
                }
            }
        }
    }
    if (creating) AlertDialog(
        onDismissRequest = { creating = false }, title = { Text("新建文件夹") },
        text = { OutlinedTextField(value = folderName, onValueChange = { folderName = it }, singleLine = true, label = { Text("文件夹名称") }) },
        confirmButton = { TextButton(enabled = folderName.isNotBlank(), onClick = { creating = false; onCreateFolder(folderName); folderName = "" }) { Text("创建") } },
        dismissButton = { TextButton(onClick = { creating = false }) { Text("取消") } },
    )
}
