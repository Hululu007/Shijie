package com.github.tvbox.osc.mobile.ui.local

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 本地配置包（TV 端 ModelSettingFragment.openLocalConfig + LocalFileActivity 同款）：
 * 先拿存储权限，再从 /sdcard/Koreplay 起浏览，选中的文件原地引用为 clan://localhost/相对路径，
 * 同目录的 ./spider.jar、./xxx.py 由 core 按配置所在目录解析，不拷贝。
 */
object LocalConfig {
    val storageRoot: File get() = Environment.getExternalStorageDirectory()

    fun hasStoragePermission(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }

    /** 绝对路径 → TV 端同款 clan://localhost/xxx；不在外部存储下返回 null */
    fun toApi(file: File): String? {
        val root = storageRoot.absolutePath.trimEnd('/')
        val path = file.absolutePath
        if (!path.startsWith("$root/")) return null
        return "clan://localhost/" + path.removePrefix("$root/")
    }

    /** clan://localhost/xxx 或 file://xxx → 文件，其它返回 null */
    fun fromApi(api: String): File? {
        val rel = when {
            api.startsWith("clan://localhost/") -> api.removePrefix("clan://localhost/")
            api.startsWith("file://") -> api.removePrefix("file://")
            else -> return null
        }
        return if (rel.startsWith("/")) File(rel) else File(storageRoot, rel)
    }

    fun isLocal(api: String): Boolean = api.startsWith("clan://localhost/") || api.startsWith("file://")

    /** 列表里显示用：clan://localhost/Pictures/悠悠/a.json → 本地 · Pictures/悠悠/a.json */
    fun display(api: String): String =
        if (isLocal(api)) "本地 · " + api.removePrefix("clan://localhost/").removePrefix("file://") else api
}

/**
 * 「选择本地文件」入口：没权限先引导授权，授权后弹出文件浏览器；选中回调 clan:// 地址和文件名。
 * 用法：val pick = rememberLocalConfigPicker { api, name -> ... }; pick()
 */
@Composable
fun rememberLocalConfigPicker(title: String, onPicked: (api: String, name: String) -> Unit): () -> Unit {
    val context = LocalContext.current
    var browsing by remember { mutableStateOf(false) }
    var askPermission by remember { mutableStateOf(false) }
    var waitingSettings by remember { mutableStateOf(false) }

    val runtimeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.all { it }) {
            browsing = true
        } else {
            Toast.makeText(context, "获取存储权限失败", Toast.LENGTH_SHORT).show()
        }
    }
    // 从系统「所有文件访问权限」设置页回来时再检查一次
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && waitingSettings) {
                waitingSettings = false
                if (LocalConfig.hasStoragePermission(context)) {
                    Toast.makeText(context, "已获得存储权限", Toast.LENGTH_SHORT).show()
                    browsing = true
                } else {
                    Toast.makeText(context, "未开启所有文件访问权限", Toast.LENGTH_SHORT).show()
                }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    if (askPermission) {
        BaseThemeOverlay {
            val scheme = MaterialTheme.colorScheme
            AlertDialog(
                onDismissRequest = { askPermission = false },
                containerColor = scheme.surface,
                title = { Text("需要存储权限") },
                text = {
                    Text(
                        "读取本地配置包需要访问手机存储。配置里引用的 spider.jar、.py 等文件会按同目录读取，" +
                            "请把整个包放在同一个文件夹（推荐 /Koreplay）。",
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        askPermission = false
                        requestStorage(context, runtimeLauncher::launch) { waitingSettings = true }
                    }) { Text("去授权") }
                },
                dismissButton = { TextButton(onClick = { askPermission = false }) { Text("取消") } },
            )
        }
    }
    if (browsing) {
        LocalFileBrowser(
            title = title,
            onDismiss = { browsing = false },
            onPick = { file ->
                val api = LocalConfig.toApi(file)
                browsing = false
                if (api == null) {
                    Toast.makeText(context, "只支持手机存储里的文件", Toast.LENGTH_SHORT).show()
                } else {
                    onPicked(api, file.nameWithoutExtension)
                }
            },
        )
    }
    return {
        if (LocalConfig.hasStoragePermission(context)) browsing = true else askPermission = true
    }
}

/** 批量选择本地 py/js 脚本，交给自定义站源聚合器统一导入。 */
@Composable
fun rememberLocalScriptMultiPicker(onPicked: (List<Uri>) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) onPicked(uris)
    }
    return {
        launcher.launch(arrayOf("*/*"))
    }
}

private fun requestStorage(context: Context, runtime: (Array<String>) -> Unit, onSettings: () -> Unit) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val activity = context as? Activity
        val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
        val ok = runCatching { (activity ?: context).startActivity(intent) }.isSuccess ||
            runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }.isSuccess
        if (ok) onSettings() else Toast.makeText(context, "无法打开权限设置，请在系统设置中手动开启", Toast.LENGTH_SHORT).show()
    } else {
        runtime(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
    }
}

/** 文件浏览器（TV 端 LocalFileActivity 的竖屏版）：默认进 /Koreplay，可回到存储根目录 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalFileBrowser(title: String, onDismiss: () -> Unit, onPick: (File) -> Unit) {
    val root = LocalConfig.storageRoot
    val start = remember {
        File(root, "Koreplay").apply { if (!exists()) mkdirs() }.takeIf { it.isDirectory } ?: root
    }
    var dir by remember { mutableStateOf(start) }
    val entries = remember(dir) {
        dir.listFiles().orEmpty()
            .filterNot { it.name.startsWith(".") }
            .sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
    }
    val atRoot = dir.absolutePath.trimEnd('/') == root.absolutePath.trimEnd('/')
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val maxHeight = com.github.tvbox.osc.mobile.ui.adaptive.adaptiveSheetHeight(0.8f)
    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState,
            sheetGesturesEnabled = false,
            containerColor = scheme.surface,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        ) {
            BackHandler(enabled = !atRoot) { dir.parentFile?.let { dir = it } }
            Column(Modifier.fillMaxWidth().heightIn(max = maxHeight).navigationBarsPadding()) {
                Column(Modifier.padding(start = 20.dp, end = 16.dp, bottom = 10.dp)) {
                    Text(title, color = scheme.onSurface, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "/" + dir.absolutePath.removePrefix(root.absolutePath).trimStart('/'),
                        color = scheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.StartEllipsis,
                    )
                }
                Row(Modifier.padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!atRoot) BrowserChip(Icons.AutoMirrored.Rounded.ArrowBack, "上一级") { dir.parentFile?.let { dir = it } }
                    BrowserChip(Icons.Rounded.Home, "存储根目录") { dir = root }
                    val koreplay = File(root, "Koreplay")
                    if (koreplay.isDirectory && dir != koreplay) BrowserChip(Icons.Rounded.FolderOpen, "Koreplay") { dir = koreplay }
                }
                Spacer(Modifier.height(8.dp))
                if (entries.isEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                        Text("这个文件夹是空的", color = scheme.outline, fontSize = 13.sp)
                    }
                } else {
                    LazyColumn(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                        items(entries, key = { it.absolutePath }) { file ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { if (file.isDirectory) dir = file else onPick(file) }
                                    .padding(horizontal = 12.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (file.isDirectory) scheme.primaryContainer.copy(alpha = 0.6f) else scheme.surfaceVariant),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        if (file.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Description,
                                        null,
                                        tint = if (file.isDirectory) scheme.primary else scheme.onSurfaceVariant,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(file.name, color = scheme.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        if (file.isDirectory) dateFormat.format(Date(file.lastModified()))
                                        else "${formatSize(file.length())} · ${dateFormat.format(Date(file.lastModified()))}",
                                        color = scheme.onSurfaceVariant,
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun BrowserChip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(scheme.surfaceVariant.copy(alpha = 0.8f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = scheme.onSurface, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, color = scheme.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / 1024f / 1024f)
    bytes >= 1024 -> "${bytes / 1024} KB"
    else -> "$bytes B"
}
