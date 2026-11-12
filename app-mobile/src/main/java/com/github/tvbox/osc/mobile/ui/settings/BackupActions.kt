package com.github.tvbox.osc.mobile.ui.settings

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.tvbox.osc.mobile.data.backup.BackupSummary
import com.github.tvbox.osc.mobile.data.backup.LocalBackupManager
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BackupActions(val backup: () -> Unit, val restore: () -> Unit)

sealed interface BackupUiState {
    data object Idle : BackupUiState
    data class Busy(val message: String) : BackupUiState
    data class Preview(val uri: Uri, val name: String, val summary: BackupSummary) : BackupUiState
    data class Saved(val name: String, val summary: BackupSummary) : BackupUiState
    data object Restored : BackupUiState
    data class Failed(val title: String, val message: String) : BackupUiState
}

class BackupViewModel(application: Application) : AndroidViewModel(application) {
    private val mutableState = MutableStateFlow<BackupUiState>(BackupUiState.Idle)
    val state = mutableState.asStateFlow()

    fun dismiss() {
        if (state.value !is BackupUiState.Busy && state.value != BackupUiState.Restored) {
            mutableState.value = BackupUiState.Idle
        }
    }

    fun pickerUnavailable() {
        mutableState.value = BackupUiState.Failed("无法选择文件", "未找到系统文件选择器")
    }

    fun backup(uri: Uri) = execute("正在备份…", "备份失败") { context ->
        val summary = LocalBackupManager.export(context, uri)
        BackupUiState.Saved(documentName(context, uri), summary)
    }

    fun inspect(uri: Uri) = execute("正在检查备份…", "备份文件不可用") { context ->
        val summary = LocalBackupManager.inspect(context, uri)
        BackupUiState.Preview(uri, documentName(context, uri), summary)
    }

    fun restore() {
        val preview = state.value as? BackupUiState.Preview ?: return
        execute("正在恢复，请稍候…", "恢复失败") { context ->
            LocalBackupManager.restore(context, preview.uri)
            BackupUiState.Restored
        }
    }

    private fun execute(busy: String, failure: String, action: (Context) -> BackupUiState) {
        if (state.value is BackupUiState.Busy || state.value == BackupUiState.Restored) return
        mutableState.value = BackupUiState.Busy(busy)
        viewModelScope.launch {
            mutableState.value = try {
                withContext(Dispatchers.IO) { action(getApplication<Application>()) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w("LocalBackup", failure, error)
                BackupUiState.Failed(failure, error.message?.takeIf { it.isNotBlank() } ?: "文件读写失败，请重试")
            }
            // 恢复结束立即退出旧进程，避免旧任务继续写回内存中的设置。
            if (state.value == BackupUiState.Restored) restartAfterRestore(getApplication())
        }
    }

    private fun documentName(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Koreplay 备份"
}

@Composable
fun rememberBackupActions(): BackupActions {
    val context = LocalContext.current
    val model: BackupViewModel = viewModel()
    val state by model.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, model, context) {
        val observer = LifecycleEventObserver { _, event ->
            // 后台启动被系统拦截时，回到前台后再次完成重启。
            if (event == Lifecycle.Event.ON_RESUME && model.state.value == BackupUiState.Restored) {
                restartAfterRestore(context)
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.koreplay.backup")) { uri ->
        uri?.let(model::backup)
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(model::inspect)
    }

    if (state != BackupUiState.Idle) {
        BaseThemeOverlay {
            val scheme = MaterialTheme.colorScheme
            val locked = state is BackupUiState.Busy || state == BackupUiState.Restored
            AlertDialog(
                onDismissRequest = model::dismiss,
                properties = DialogProperties(dismissOnBackPress = !locked, dismissOnClickOutside = !locked),
                containerColor = scheme.surface,
                title = {
                    Text(when (val current = state) {
                        is BackupUiState.Busy -> current.message
                        is BackupUiState.Preview -> "恢复这个备份？"
                        is BackupUiState.Saved -> "备份已保存"
                        is BackupUiState.Restored -> "恢复完成"
                        is BackupUiState.Failed -> current.title
                        BackupUiState.Idle -> ""
                    })
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (val current = state) {
                            is BackupUiState.Busy -> Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                                Text("完成后会显示结果", color = scheme.onSurfaceVariant)
                            }
                            is BackupUiState.Preview -> {
                                Text(current.name)
                                Text(formatBackupTime(current.summary.createdAt), color = scheme.onSurfaceVariant)
                                Text("${current.summary.collections} 条收藏 · ${current.summary.records} 条播放历史")
                                Text("将覆盖当前接口、收藏、历史和设置。恢复完成后将重新启动应用。", color = scheme.onSurfaceVariant)
                            }
                            is BackupUiState.Saved -> {
                                Text(current.name)
                                Text("已保存接口、收藏、播放历史和设置，可通过“本地恢复”重新导入。", color = scheme.onSurfaceVariant)
                            }
                            is BackupUiState.Restored -> Text("数据已恢复，正在重新启动…")
                            is BackupUiState.Failed -> Text(current.message)
                            BackupUiState.Idle -> Unit
                        }
                    }
                },
                confirmButton = {
                    when (state) {
                        is BackupUiState.Busy, BackupUiState.Idle -> Unit
                        is BackupUiState.Preview -> TextButton(onClick = model::restore) { Text("恢复") }
                        is BackupUiState.Restored -> TextButton(onClick = { restartAfterRestore(context) }) { Text("重新启动") }
                        else -> TextButton(onClick = model::dismiss) { Text("完成") }
                    }
                },
                dismissButton = {
                    if (state is BackupUiState.Preview) TextButton(onClick = model::dismiss) { Text("取消") }
                },
            )
        }
    }

    return remember(model, exportPicker, importPicker) {
        BackupActions(
            backup = {
                try {
                    val time = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    exportPicker.launch("Koreplay_$time.korebackup")
                } catch (_: ActivityNotFoundException) {
                    model.pickerUnavailable()
                }
            },
            restore = {
                try {
                    importPicker.launch(arrayOf("*/*"))
                } catch (_: ActivityNotFoundException) {
                    model.pickerUnavailable()
                }
            },
        )
    }
}

private fun formatBackupTime(time: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(time))
