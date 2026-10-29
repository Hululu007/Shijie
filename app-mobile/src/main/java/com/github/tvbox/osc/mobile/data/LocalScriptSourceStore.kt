package com.github.tvbox.osc.mobile.data

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.github.tvbox.osc.mobile.ui.local.LocalConfig
import com.orhanobut.hawk.Hawk
import java.io.File
import java.security.MessageDigest

/** PeekPro 自定义站源的本地脚本聚合存储。 */
object LocalScriptSourceStore {
    private const val STORAGE_KEY = "koreplay_local_script_sources"
    private const val DIRECTORY = "Koreplay/peekpro_sources"
    private const val AGGREGATE_NAME = "sources.json"
    private const val CUSTOM_CONFIG_NAME = "自定义站源"
    private val gson = Gson()

    data class Record(
        val id: String,
        val name: String,
        val key: String,
        val path: String,
        val type: String,
        val apiUrl: String? = null,
        val siteType: Int? = null,
        val ext: String? = null,
        val header: String? = null,
    )

    fun aggregateApi(): String = "clan://localhost/$DIRECTORY/$AGGREGATE_NAME"

    fun configName(): String = CUSTOM_CONFIG_NAME

    fun records(): List<Record> {
        val raw = Hawk.get(STORAGE_KEY, "[]") ?: "[]"
        return runCatching {
            gson.fromJson(raw, Array<Record>::class.java)?.toList().orEmpty()
        }.getOrDefault(emptyList())
    }

    fun importUris(context: Context, uris: List<Uri>): Int {
        val directory = managedDirectory().apply { mkdirs() }
        val imported = ArrayList<Record>()
        uris.forEach { uri ->
            val name = displayName(context, uri) ?: uri.lastPathSegment ?: return@forEach
            val extension = extension(name) ?: return@forEach
            val existingPath = records().firstOrNull {
                File(it.path).name.equals(name, ignoreCase = true)
            }?.path
            val target = File(directory, existingPath?.let { File(it).name } ?: uniqueFileName(directory, name))
            val copied = runCatching {
                val input = context.contentResolver.openInputStream(uri) ?: return@runCatching false
                input.use {
                    target.outputStream().use { output ->
                        it.copyTo(output)
                    }
                }
                true
            }.getOrDefault(false)
            if (copied) imported += upsertRecord(target, extension)
        }
        if (imported.isEmpty()) return 0
        val merged = records().toMutableList()
        imported.forEach { record ->
            val index = merged.indexOfFirst { it.path == record.path }
            if (index >= 0) merged[index] = record else merged += record
        }
        saveRecords(merged)
        rebuildAggregate(merged)
        return imported.size
    }

    fun importFiles(files: List<File>): Int {
        val directory = managedDirectory().apply { mkdirs() }
        val imported = ArrayList<Record>()
        files.forEach { source ->
            val extension = extension(source.name) ?: return@forEach
            if (!source.exists() || !source.isFile) return@forEach
            val existingPath = records().firstOrNull {
                File(it.path).name.equals(source.name, ignoreCase = true)
            }?.path
            val target = File(directory, existingPath?.let { File(it).name } ?: uniqueFileName(directory, source.name))
            val copied = runCatching { source.inputStream().use { input -> target.outputStream().use { input.copyTo(it) } } }
                .isSuccess
            if (copied) imported += upsertRecord(target, extension)
        }
        if (imported.isEmpty()) return 0
        val merged = records().toMutableList()
        imported.forEach { record ->
            val index = merged.indexOfFirst { it.path == record.path }
            if (index >= 0) merged[index] = record else merged += record
        }
        saveRecords(merged)
        rebuildAggregate(merged)
        return imported.size
    }

    fun addHttpSource(
        name: String,
        key: String,
        apiUrl: String,
        siteType: Int,
        ext: String? = null,
        header: String? = null,
    ): Boolean {
        val cleanUrl = apiUrl.trim()
        if (name.isBlank() || key.isBlank() || cleanUrl.isBlank()) return false
        val merged = records().toMutableList()
        val record = Record(
            id = digest("http|$cleanUrl|$key").take(16),
            name = name.trim(),
            key = key.trim(),
            path = "",
            type = "t4",
            apiUrl = cleanUrl,
            siteType = siteType,
            ext = ext?.trim()?.takeIf { it.isNotBlank() },
            header = header?.trim()?.takeIf { it.isNotBlank() },
        )
        val index = merged.indexOfFirst { it.id == record.id || it.key == record.key || it.apiUrl == cleanUrl }
        if (index >= 0) merged[index] = record else merged += record
        saveRecords(merged)
        rebuildAggregate(merged)
        return true
    }

    fun updateRecord(record: Record): Boolean {
        val cleanName = record.name.trim()
        val cleanKey = record.key.trim()
        val cleanUrl = record.apiUrl?.trim().orEmpty()
        if (cleanName.isBlank() || cleanKey.isBlank()) return false
        if (record.path.isBlank() && cleanUrl.isBlank()) return false
        val merged = records().toMutableList()
        val index = merged.indexOfFirst { it.id == record.id }
        if (index < 0) return false
        if (merged.withIndex().any { it.index != index && it.value.key == cleanKey }) return false
        merged[index] = record.copy(
            name = cleanName,
            key = cleanKey,
            apiUrl = cleanUrl.takeIf { it.isNotBlank() },
            ext = record.ext?.trim()?.takeIf { it.isNotBlank() },
            header = record.header?.trim()?.takeIf { it.isNotBlank() },
        )
        saveRecords(merged)
        rebuildAggregate(merged)
        return true
    }

    fun deleteRecord(id: String): Boolean {
        val merged = records().filterNot { it.id == id }
        if (merged.size == records().size) return false
        if (merged.isEmpty()) {
            deleteAll()
        } else {
            saveRecords(merged)
            rebuildAggregate(merged)
        }
        return true
    }

    fun deleteAll(): Boolean {
        val changed = records().isNotEmpty() || managedDirectory().exists()
        Hawk.put(STORAGE_KEY, "[]")
        managedDirectory().deleteRecursively()
        return changed
    }

    fun isAggregate(url: String): Boolean = url.trim() == aggregateApi()

    private fun upsertRecord(file: File, extension: String): Record {
        val path = file.absolutePath
        val old = records().firstOrNull { it.path == path }
        val id = old?.id ?: digest(path).take(16)
        val type = extension.lowercase()
        val prefix = if (type == "py") "py_" else "js_"
        return Record(
            id = id,
            name = old?.name ?: file.nameWithoutExtension,
            key = old?.key ?: prefix + digest(path).take(12),
            path = path,
            type = type,
            ext = old?.ext,
            header = old?.header,
        )
    }

    private fun rebuildAggregate(items: List<Record>) {
        val sites = JsonArray()
        items.forEach { item ->
            val site = JsonObject()
            site.addProperty("key", item.key)
            site.addProperty("name", item.name)
            site.addProperty("type", item.siteType ?: 3)
            site.addProperty(
                "api",
                item.apiUrl ?: (LocalConfig.toApi(File(item.path)) ?: item.path),
            )
            addFlexibleProperty(site, "ext", item.ext)
            addFlexibleProperty(site, "header", item.header)
            site.addProperty("searchable", 1)
            site.addProperty("quickSearch", 1)
            site.addProperty("changeable", 1)
            sites.add(site)
        }
        val root = JsonObject().apply { add("sites", sites) }
        val output = File(managedDirectory(), AGGREGATE_NAME)
        output.parentFile?.mkdirs()
        output.writeText(gson.toJson(root), Charsets.UTF_8)
    }

    private fun addFlexibleProperty(target: JsonObject, name: String, raw: String?) {
        val value = raw?.trim().orEmpty()
        if (value.isBlank()) return
        val json = runCatching { JsonParser.parseString(value) }.getOrNull()
        if (json != null && !json.isJsonNull) target.add(name, json) else target.addProperty(name, value)
    }

    private fun saveRecords(items: List<Record>) {
        Hawk.put(STORAGE_KEY, gson.toJson(items))
    }

    private fun managedDirectory(): File = File(Environment.getExternalStorageDirectory(), DIRECTORY)

    private fun extension(name: String): String? = when {
        name.endsWith(".py", ignoreCase = true) -> "py"
        name.endsWith(".js", ignoreCase = true) -> "js"
        else -> null
    }

    private fun uniqueFileName(directory: File, original: String): String {
        val clean = original.substringAfterLast('/').substringAfterLast('\\').ifBlank { "source.js" }
        val base = clean.substringBeforeLast('.', clean)
        val suffix = clean.substringAfterLast('.', "js")
        var candidate = clean
        var index = 2
        while (File(directory, candidate).exists()) {
            candidate = "$base-$index.$suffix"
            index++
        }
        return candidate
    }

    private fun displayName(context: Context, uri: Uri): String? {
        if (uri.scheme == "file") return uri.path?.substringAfterLast('/')
        val cursor: Cursor? = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        }.getOrNull()
        cursor?.use { if (it.moveToFirst()) return it.getString(0) }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun digest(value: String): String {
        val bytes = MessageDigest.getInstance("MD5").digest(value.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
