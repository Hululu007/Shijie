package com.github.tvbox.osc.mobile.plugins.manager.files

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class BrowserFile(
    val uri: Uri,
    val name: String,
    val mime: String,
    val size: Long,
    val modified: Long,
    val flags: Int,
) {
    val directory get() = mime == DocumentsContract.Document.MIME_TYPE_DIR
}

internal data class FileBrowserState(
    val folder: Uri? = null,
    /** Display names from the granted root down to the current folder; blank until read. */
    val path: List<String> = emptyList(),
    val files: List<BrowserFile> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
    val canCreate: Boolean = false,
    val message: String? = null,
) {
    val name: String get() = path.lastOrNull()?.takeIf { it.isNotBlank() } ?: "本地文件"
    val depth: Int get() = (path.size - 1).coerceAtLeast(0)
}

/** Uses only the folder the user explicitly grants through the system picker. */
internal class FileBrowserViewModel(application: Application, private val saved: SavedStateHandle) : AndroidViewModel(application) {
    private val resolver = application.contentResolver
    private val preferences = application.getSharedPreferences("local-file-browser", 0)
    private val mutableState = MutableStateFlow(FileBrowserState())
    val state = mutableState.asStateFlow()
    private var loadingJob: Job? = null
    private var generation = 0
    private var folders = saved.get<ArrayList<String>>("folders") ?: arrayListOf<String>().apply {
        preferences.getString("tree", null)?.let { tree ->
            runCatching { DocumentsContract.buildDocumentUriUsingTree(Uri.parse(tree), DocumentsContract.getTreeDocumentId(Uri.parse(tree))) }
                .getOrNull()?.let { add(it.toString()) }
        }
    }
    private var names = saved.get<ArrayList<String>>("names")?.takeIf { it.size == folders.size }
        ?: ArrayList(List(folders.size) { "" })

    init { refresh() }

    fun chooseTree(uri: Uri) {
        try {
            val previousTree = preferences.getString("tree", null)
            try {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            } catch (readOnly: SecurityException) {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val document = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
            folders = arrayListOf(document.toString())
            names = arrayListOf("")
            rememberFolders()
            preferences.edit().putString("tree", uri.toString()).apply()
            // Keep only this browser's previous grant; other app permissions are untouched.
            resolver.persistedUriPermissions.filter { it.uri.toString() == previousTree && it.uri != uri }.forEach {
                val flags = (if (it.isReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0) or
                    (if (it.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
                runCatching { resolver.releasePersistableUriPermission(it.uri, flags) }
            }
            refresh()
        } catch (error: Exception) {
            report("无法访问这个文件夹，请重新选择")
        }
    }

    fun enter(file: BrowserFile) {
        if (!file.directory) return
        folders = ArrayList(folders).apply { add(file.uri.toString()) }
        names = ArrayList(names).apply { add(file.name) }
        rememberFolders()
        refresh()
    }

    /** Returns to an ancestor shown in the breadcrumb; [depth] 0 is the granted root. */
    fun jumpTo(depth: Int) {
        if (depth < 0 || depth >= folders.size - 1) return
        folders = ArrayList(folders.take(depth + 1))
        names = ArrayList(names.take(depth + 1))
        rememberFolders()
        refresh()
    }

    fun up(): Boolean {
        if (folders.size <= 1) return false
        jumpTo(folders.size - 2)
        return true
    }

    fun report(message: String?) { mutableState.value = mutableState.value.copy(message = message) }

    fun refresh() {
        loadingJob?.cancel()
        val version = ++generation
        val folder = folders.lastOrNull()?.let(Uri::parse)
        if (folder == null) {
            mutableState.value = FileBrowserState()
            return
        }
        val current = mutableState.value
        // A refresh of the same folder keeps the old list on screen until the new one arrives.
        mutableState.value = FileBrowserState(folder = folder, path = names.toList(), loading = true,
            files = if (current.folder == folder) current.files else emptyList(), canCreate = current.canCreate && current.folder == folder)
        loadingJob = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val parent = readDocument(folder)
                    val children = DocumentsContract.buildChildDocumentsUriUsingTree(folder, DocumentsContract.getDocumentId(folder))
                    val entries = mutableListOf<BrowserFile>()
                    val cursor = resolver.query(children, columns, null, null, null)
                        ?: error("无法读取文件夹")
                    cursor.use {
                        while (it.moveToNext()) {
                            entries += BrowserFile(
                                DocumentsContract.buildDocumentUriUsingTree(folder, it.getString(0)),
                                it.getString(1) ?: "未命名", it.getString(2) ?: "application/octet-stream",
                                it.getLong(3), it.getLong(4), it.getInt(5),
                            )
                        }
                    }
                    parent to entries.sortedWith(compareBy<BrowserFile> { !it.directory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                }
                if (version == generation) {
                    val (parent, entries) = result
                    names = ArrayList(names).apply { this[lastIndex] = parent.name }
                    rememberFolders()
                    mutableState.value = FileBrowserState(folder, names.toList(), entries,
                        canCreate = parent.flags and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE != 0)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (version == generation) mutableState.value = FileBrowserState(folder, names.toList(), failed = true)
            }
        }
    }

    fun createFolder(name: String) {
        val folder = state.value.folder ?: return
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == ".." || trimmed.contains('/')) {
            report("请输入有效的文件夹名称")
            return
        }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    checkNotNull(DocumentsContract.createDocument(resolver, folder, DocumentsContract.Document.MIME_TYPE_DIR, trimmed))
                }
                if (state.value.folder == folder) refresh()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { report("创建失败，请检查文件夹访问权限") }
        }
    }

    private fun rememberFolders() {
        saved["folders"] = ArrayList(folders)
        saved["names"] = ArrayList(names)
    }

    private fun readDocument(uri: Uri): BrowserFile {
        return resolver.query(uri, columns, null, null, null)?.use {
            check(it.moveToFirst())
            BrowserFile(uri, it.getString(1) ?: "本地文件", it.getString(2) ?: "application/octet-stream", it.getLong(3), it.getLong(4), it.getInt(5))
        } ?: error("无法读取文件夹")
    }

    private companion object {
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_FLAGS)
    }
}
