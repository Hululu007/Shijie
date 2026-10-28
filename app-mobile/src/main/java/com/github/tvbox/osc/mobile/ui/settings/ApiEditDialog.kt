package com.github.tvbox.osc.mobile.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.mobile.data.ApiLine

/** 新增 / 编辑接口弹窗，对应 T4ApiConfigPage 的 _showConfigDialog */
@Composable
fun ApiEditDialog(
    original: ApiLine?,
    onDismiss: () -> Unit,
    onConfirm: (name: String, url: String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var name by remember(original) { mutableStateOf(original?.name.orEmpty()) }
    var url by remember(original) { mutableStateOf(original?.url.orEmpty()) }
    // 本地配置包：TV 端同款，存储权限 + 文件浏览，原地引用 clan://localhost/
    val pickLocal = com.github.tvbox.osc.mobile.ui.local.rememberLocalConfigPicker("选择点播配置文件") { api, fileName ->
        url = api
        if (name.isBlank()) name = fileName
    }

    BaseThemeOverlay {
    val scheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = scheme.surface,
        title = {
            Text(
                text = if (original == null) "新增接口" else "编辑接口",
                color = scheme.onSurface,
            )
        },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("线路名称") },
                    placeholder = { Text("请输入线路名称") },
                    shape = RoundedCornerShape(4.dp),
                )
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("接口链接") },
                        placeholder = { Text("输入网络链接或本地路径") },
                        shape = RoundedCornerShape(4.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = {
                            val text = clipboard.getText()?.text
                            if (text.isNullOrBlank()) {
                                Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show()
                            } else {
                                url = text.trim()
                            }
                        },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = scheme.primary,
                            contentColor = scheme.onPrimary,
                        ),
                    ) {
                        Icon(
                            Icons.Rounded.ContentPaste,
                            contentDescription = "粘贴链接",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = pickLocal,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(),
                    ) {
                        Icon(
                            Icons.Rounded.FolderOpen,
                            contentDescription = "选择本地文件",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "本地配置包放在同一文件夹（推荐 /Koreplay），spider.jar、.py 会按同目录读取",
                    color = scheme.onSurfaceVariant,
                    fontSize = 12.sp,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (name.isBlank()) {
                        Toast.makeText(context, "请输入线路名称", Toast.LENGTH_SHORT).show()
                        return@TextButton
                    }
                    if (url.isBlank()) {
                        Toast.makeText(context, "请输入接口链接", Toast.LENGTH_SHORT).show()
                        return@TextButton
                    }
                    onConfirm(name.trim(), url.trim())
                },
            ) {
                Text("确定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
    }
}
