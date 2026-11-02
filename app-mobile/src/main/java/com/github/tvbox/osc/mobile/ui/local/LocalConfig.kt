package com.github.tvbox.osc.mobile.ui.local

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import java.io.File

/**
 * 本地配置包：系统文件选择器选文件，解析成真实路径后原地引用为 clan://localhost/相对路径，不拷贝。
 * core 按 clan://localhost 解析到 /sdcard，同目录的 ./spider.jar、./xxx.py 由 core 按配置所在目录读取。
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

    /** content:// → 真实路径，解析失败返回 null */
    fun fromContentUri(context: Context, uri: Uri): String? = runCatching {
        when {
            uri.scheme == "file" -> uri.path
            DocumentsContract.isDocumentUri(context, uri) -> documentPath(context, uri)
            else -> dataColumn(context, uri)
        }
    }.getOrNull()?.takeIf { it.isNotBlank() && File(it).isFile }

    private fun documentPath(context: Context, uri: Uri): String? {
        val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return dataColumn(context, uri)
        return when (uri.authority) {
            "com.android.externalstorage.documents" -> {
                val parts = docId.split(":", limit = 2)
                if (parts.size != 2) return null
                val volume = if (parts[0].equals("primary", ignoreCase = true)) {
                    storageRoot.absolutePath
                } else {
                    "/storage/" + parts[0]
                }
                "$volume/${parts[1]}"
            }
            "com.android.providers.downloads.documents" ->
                if (docId.startsWith("raw:")) docId.removePrefix("raw:") else dataColumn(context, uri)
            else -> dataColumn(context, uri)
        }
    }

    private fun dataColumn(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}

/**
 * 「选择本地文件」入口：存储权限 + 系统文件选择器，选中后回调 clan:// 地址和文件名。
 * 用法：val pick = rememberLocalConfigPicker { api, name -> ... }; pick()
 */
@Composable
fun rememberLocalConfigPicker(title: String, onPicked: (api: String, name: String) -> Unit): () -> Unit {
    val context = LocalContext.current
    var askPermission by remember { mutableStateOf(false) }
    var waitingSettings by remember { mutableStateOf(false) }

    val runtimeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.all { it }) {
            askPermission = false
        } else {
            Toast.makeText(context, "获取存储权限失败", Toast.LENGTH_SHORT).show()
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && waitingSettings) {
                waitingSettings = false
                if (LocalConfig.hasStoragePermission(context)) {
                    Toast.makeText(context, "已获得存储权限", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "未开启所有文件访问权限", Toast.LENGTH_SHORT).show()
                }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val path = LocalConfig.fromContentUri(context, uri)
        val file = path?.let { File(it) }
        val api = file?.let { LocalConfig.toApi(it) }
        if (api == null) {
            Toast.makeText(context, "读不到这个文件的路径，请从手机存储里选", Toast.LENGTH_SHORT).show()
        } else {
            onPicked(api, file.nameWithoutExtension)
        }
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
                        requestStorage(context, runtimeLauncher::launch) { waitingSettings = true }
                    }) { Text("去授权") }
                },
                dismissButton = { TextButton(onClick = { askPermission = false }) { Text("取消") } },
            )
        }
    }

    return {
        if (LocalConfig.hasStoragePermission(context)) {
            launcher.launch(arrayOf("*/*"))
        } else {
            askPermission = true
        }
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
