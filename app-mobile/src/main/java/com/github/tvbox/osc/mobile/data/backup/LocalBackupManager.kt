package com.github.tvbox.osc.mobile.data.backup

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Environment
import androidx.annotation.WorkerThread
import androidx.room.RoomDatabase
import com.github.tvbox.osc.data.AppDataManager
import com.github.tvbox.osc.mobile.BuildConfig
import com.orhanobut.hawk.Hawk
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.ZipEntry
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.concurrent.withLock
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

data class BackupSummary(
    val createdAt: Long,
    val records: Int,
    val collections: Int,
    val cacheEntries: Int,
    val preferences: Int,
    val files: Int,
    val appVersion: String,
)

/** 使用逻辑快照备份，数据库始终由 Room 管理，恢复结束后由界面重启应用。 */
object LocalBackupManager {
    private val operationLock = ReentrantLock()
    private const val FORMAT = "koreplay.mobile.backup"
    private const val VERSION = 1
    private const val MAX_JSON_BYTES = 32L * 1024 * 1024
    private const val MAX_FILE_BYTES = 64L * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 256L * 1024 * 1024
    private const val MAX_ARCHIVE_BYTES = 192L * 1024 * 1024
    private const val MAX_ENTRIES = 4096

    @WorkerThread
    fun export(context: Context, uri: Uri): BackupSummary = guarded("备份失败") {
        operationLock.withLock {
            withWorkspace(context) { workspace ->
                val archive = File(workspace, "export.korebackup")
                val summary = exportToFile(BackupStore.create(context), archive)
                val output = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("无法写入所选备份文件")
                output.use { destination -> archive.inputStream().use { copyLimited(it, destination, MAX_ARCHIVE_BYTES) } }
                summary
            }
        }
    }

    @WorkerThread
    fun inspect(context: Context, uri: Uri): BackupSummary = guarded("无法读取备份") {
        operationLock.withLock {
            withWorkspace(context) { workspace ->
                val archive = copyDocument(context, uri, workspace)
                inspectFile(BackupStore.create(context), archive)
            }
        }
    }

    @WorkerThread
    fun restore(context: Context, uri: Uri): BackupSummary = guarded("恢复失败") {
        operationLock.withLock {
            withWorkspace(context) { workspace ->
                val archive = copyDocument(context, uri, workspace)
                restoreFile(BackupStore.create(context), archive)
            }
        }
    }

    internal fun exportToFile(store: BackupStore, archive: File): BackupSummary = guarded("备份失败") {
        withWorkspace(store.context) { workspace ->
            val schema = readBackupSchema(store.database.openHelper.writableDatabase)
            var databaseJson: JSONObject? = null
            store.database.runInTransaction {
                databaseJson = exportDatabase(store.database.openHelper.writableDatabase, schema)
            }
            val preferences = snapshotPreferences(store)
            val snapshot = JSONObject().put("database", requireNotNull(databaseJson)).put("preferences", encodePreferences(preferences))
            val snapshotFile = File(workspace, "snapshot.json")
            val snapshotBytes = snapshot.toString().toByteArray(Charsets.UTF_8)
            if (snapshotBytes.size > MAX_JSON_BYTES) throw IOException("历史和设置数据超过 32 MB 备份上限")
            snapshotFile.writeBytes(snapshotBytes)
            val assets = collectAssets(store)
            if (assets.size + 2 > MAX_ENTRIES) throw IOException("配套文件数量超过备份上限")
            val manifestFiles = JSONArray()
            var total = snapshotFile.length()
            val stagedAssets = assets.map { (path, source) ->
                val staged = File(workspace, "asset-${manifestFiles.length()}")
                source.inputStream().use { input -> staged.outputStream().use { copyLimited(input, it, MAX_FILE_BYTES) } }
                total += staged.length()
                if (total > MAX_TOTAL_BYTES) throw IOException("备份内容超过 256 MB 上限")
                manifestFiles.put(JSONObject().put("path", path).put("size", staged.length()).put("sha256", sha256(staged)))
                path to staged
            }
            val manifest = JSONObject().put("format", FORMAT).put("version", VERSION)
                .put("createdAt", System.currentTimeMillis()).put("appVersion", BuildConfig.VERSION_NAME)
                .put("roots", JSONObject(store.assetRoots().mapValues { it.value.absolutePath }))
                .put("snapshotSha256", sha256(snapshotFile)).put("files", manifestFiles)
            ZipOutputStream(archive.outputStream().buffered()).use { zip ->
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(manifest.toString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                writeZipFile(zip, "snapshot.json", snapshotFile)
                stagedAssets.forEach { (path, staged) -> writeZipFile(zip, "assets/$path", staged) }
            }
            if (archive.length() > MAX_ARCHIVE_BYTES) throw IOException("备份文件超过 192 MB 上限")
            // 导出前复用恢复校验，确保保存的文件能被当前应用完整读取。
            inspectFile(store, archive)
        }
    }

    internal fun inspectFile(store: BackupStore, archive: File): BackupSummary = guarded("无法读取备份") {
        withWorkspace(store.context) { workspace -> validate(store, archive, workspace).summary }
    }

    internal fun restoreFile(store: BackupStore, archive: File): BackupSummary = guarded("恢复失败") {
        withWorkspace(store.context) { workspace ->
            val backup = validate(store, archive, workspace)
            val beforePreferences = snapshotPreferences(store)
            val preferenceNames = (beforePreferences.keys + backup.preferences.keys).sorted()
            val files = prepareFiles(store, backup.assets)
            var completed = false
            try {
                store.database.runInTransaction {
                    val currentSchema = readBackupSchema(store.database.openHelper.writableDatabase)
                    if (currentSchema != backup.database.schema) throw IOException("数据库结构已变化，请重新选择备份")
                    restoreDatabase(store.database.openHelper.writableDatabase, backup.database)
                    files.forEach { it.install() }
                    preferenceNames.forEach { name ->
                        if (!replacePreferences(store.preferences(name), backup.preferences[name].orEmpty())) {
                            throw IOException("保存设置失败，正在还原原有数据")
                        }
                    }
                    store.rebindPreferences()
                }
                completed = true
                backup.summary
            } catch (failure: Throwable) {
                preferenceNames.forEach { name ->
                    try {
                        if (!replacePreferences(store.preferences(name), beforePreferences[name].orEmpty())) {
                            failure.addSuppressed(IOException("还原设置失败：$name"))
                        }
                    } catch (rollback: Throwable) {
                        failure.addSuppressed(rollback)
                    }
                }
                files.asReversed().forEach { plan ->
                    try { plan.rollback() } catch (rollback: Throwable) { failure.addSuppressed(rollback) }
                }
                try { store.rebindPreferences() } catch (rollback: Throwable) { failure.addSuppressed(rollback) }
                throw failure
            } finally {
                files.forEach { it.cleanup(completed) }
            }
        }
    }

    private data class ValidatedBackup(
        val summary: BackupSummary,
        val database: ValidatedDatabase,
        val preferences: PreferenceValues,
        val assets: Map<String, File>,
    )

    private fun validate(store: BackupStore, archive: File, workspace: File): ValidatedBackup {
        if (!archive.isFile || archive.length() == 0L || archive.length() > MAX_ARCHIVE_BYTES) throw IOException("备份文件为空或超过 192 MB 上限")
        val extracted = linkedMapOf<String, File>()
        var total = 0L
        ZipFile(archive).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val name = entry.name
                if (entry.isDirectory || extracted.containsKey(name) || extracted.size >= MAX_ENTRIES ||
                    (name != "manifest.json" && name != "snapshot.json" && (!name.startsWith("assets/") || !validAssetName(name.removePrefix("assets/"))))
                ) throw IOException("备份包含重复、无效或过多的文件")
                val target = File(workspace, "entry-${extracted.size}")
                val limit = if (name == "manifest.json" || name == "snapshot.json") MAX_JSON_BYTES else MAX_FILE_BYTES
                val checksum = CRC32()
                val size = CheckedInputStream(zip.getInputStream(entry), checksum).use { input ->
                    target.outputStream().use { copyLimited(input, it, minOf(limit, MAX_TOTAL_BYTES - total)) }
                }
                if (size != entry.size || checksum.value != entry.crc) throw IOException("备份文件校验失败，文件可能已损坏")
                total += size
                extracted[name] = target
            }
        }
        val manifest = JSONObject(extracted["manifest.json"]?.readText(Charsets.UTF_8) ?: throw IOException("不是有效的 Koreplay 备份文件"))
        if (manifest.getString("format") != FORMAT || manifest.getInt("version") != VERSION) throw IOException("备份格式或版本不受支持")
        if (manifest.getLong("createdAt") <= 0) throw IOException("备份时间无效")
        val snapshotFile = extracted["snapshot.json"] ?: throw IOException("备份缺少数据库和设置")
        if (sha256(snapshotFile) != manifest.getString("snapshotSha256")) throw IOException("备份内容校验失败，文件可能已损坏")
        val snapshot = JSONObject(snapshotFile.readText(Charsets.UTF_8))
        val databaseJson = snapshot.getJSONObject("database")
        val database = validateDatabase(databaseJson, readBackupSchema(store.database.openHelper.writableDatabase))
        val preferences = decodePreferences(snapshot.getJSONObject("preferences"))
        val assets = linkedMapOf<String, File>()
        val manifestFiles = manifest.getJSONArray("files")
        if (manifestFiles.length() != extracted.size - 2) throw IOException("备份文件清单不完整")
        for (index in 0 until manifestFiles.length()) {
            val file = manifestFiles.getJSONObject(index)
            val path = file.getString("path")
            if (!validAssetName(path) || assets.containsKey(path)) throw IOException("备份配套文件名称无效")
            val asset = extracted["assets/$path"] ?: throw IOException("备份配套文件缺失")
            if (asset.length() != file.getLong("size") || sha256(asset) != file.getString("sha256")) throw IOException("备份配套文件校验失败")
            assets[path] = asset
        }
        val oldRoots = manifest.getJSONObject("roots")
        val relocation = store.assetRoots().map { (key, directory) ->
            val original = oldRoots.getString(key)
            if (!original.startsWith('/') || original.length > 4096 || original.contains('\u0000')) throw IOException("备份中的原始目录无效")
            original to directory.absolutePath
        }.toMap()
        val relocated = relocatePreferences(store.context, preferences, relocation)
        return ValidatedBackup(summary(manifest, databaseJson, preferences), database, relocated, assets)
    }

    private fun summary(manifest: JSONObject, database: JSONObject, preferences: PreferenceValues): BackupSummary {
        val tables = database.getJSONArray("tables")
        val counts = (0 until tables.length()).associate { index ->
            tables.getJSONObject(index).let { it.getString("name") to it.getJSONArray("rows").length() }
        }
        return BackupSummary(manifest.getLong("createdAt"), counts.getValue("vodRecord"), counts.getValue("vodCollect"),
            counts.getValue("cache"), preferences.values.sumOf { it.size }, manifest.getJSONArray("files").length(), manifest.getString("appVersion"))
    }

    private fun snapshotPreferences(store: BackupStore): PreferenceValues =
        (store.preferenceNames() + setOf("Hawk2", "crypto.KEY_256")).associateWith { name ->
            store.preferences(name).all.mapNotNull { (key, value) ->
                if (value == null) null else key to if (value is Set<*>) value.toSet() else value
            }.toMap()
        }

    private fun collectAssets(store: BackupStore): Map<String, File> {
        val result = sortedMapOf<String, File>()
        store.assetRoots().forEach { (group, directory) ->
            if (directory.exists()) {
                val children = directory.listFiles() ?: throw IOException("无法读取配套文件目录：$group")
                children.filter { it.isFile && validAssetName("$group/${it.name}") }.forEach { file ->
                    if (file.canonicalFile.parentFile != directory.canonicalFile) throw IOException("配套文件指向了目录之外")
                    result["$group/${file.name}"] = file
                }
            }
        }
        return result
    }

    private fun validAssetName(path: String): Boolean {
        val pieces = path.split('/')
        if (pieces.size != 2) return false
        val (group, name) = pieces
        if (name.isBlank() || name.length > 240 || name == "." || name == ".." || name.any { it == '\\' || it == ':' || it.isISOControl() }) return false
        return when (group) {
            "fonts" -> name.substringAfterLast('.', "").lowercase() in setOf("ttf", "otf", "ttc")
            "wallpapers" -> name.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif")
            "sources" -> name == "sources.json" || name.substringAfterLast('.', "").lowercase() in setOf("js", "py")
            else -> false
        }
    }

    private fun prepareFiles(store: BackupStore, incoming: Map<String, File>): List<FileReplacement> {
        val existing = collectAssets(store)
        val roots = store.assetRoots()
        val plans = mutableListOf<FileReplacement>()
        try {
            (existing.keys + incoming.keys).sorted().forEach { path ->
                val root = roots.getValue(path.substringBefore('/'))
                if (!root.exists() && !root.mkdirs()) throw IOException("无法创建配套文件目录")
                val destination = File(root, path.substringAfter('/'))
                if (destination.canonicalFile.parentFile != root.canonicalFile) throw IOException("配套文件路径越界")
                val token = UUID.randomUUID().toString()
                val temporary = File(root, ".backup-stage-$token")
                val rollback = File(root, ".backup-rollback-$token")
                val plan = FileReplacement(destination, temporary, rollback, incoming.containsKey(path))
                plans += plan
                incoming[path]?.inputStream()?.use { input -> temporary.outputStream().use { output -> copyLimited(input, output, MAX_FILE_BYTES) } }
            }
            return plans
        } catch (failure: Throwable) {
            plans.forEach { it.cleanup(false) }
            throw failure
        }
    }

    private class FileReplacement(val target: File, val temporary: File, val previous: File, val hasIncoming: Boolean) {
        private var movedOriginal = false
        private var installed = false
        fun install() {
            if (target.exists()) {
                if (!target.isFile || !target.renameTo(previous)) throw IOException("无法保存配套文件的恢复副本")
                movedOriginal = true
            }
            if (hasIncoming) {
                if (!temporary.renameTo(target)) throw IOException("无法写入恢复的配套文件")
                installed = true
            }
        }
        fun rollback() {
            if (installed && target.exists() && !target.delete()) throw IOException("无法撤销配套文件更新")
            if (movedOriginal && !previous.renameTo(target)) throw IOException("无法还原配套文件")
            installed = false
            movedOriginal = false
        }
        fun cleanup(success: Boolean) {
            temporary.delete()
            if (success) previous.delete()
        }
    }

    private fun copyDocument(context: Context, uri: Uri, workspace: File): File {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("无法读取所选备份文件")
        return File(workspace, "import.korebackup").also { file ->
            input.use { source -> file.outputStream().use { copyLimited(source, it, MAX_ARCHIVE_BYTES) } }
        }
    }

    private fun writeZipFile(zip: ZipOutputStream, name: String, file: File) {
        zip.putNextEntry(ZipEntry(name))
        file.inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun copyLimited(input: InputStream, output: OutputStream, maximum: Long): Long {
        val buffer = ByteArray(64 * 1024)
        var count = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return count
            count += read
            if (count > maximum) throw IOException("备份文件超过大小限制")
            output.write(buffer, 0, read)
        }
    }

    private inline fun <T> withWorkspace(context: Context, block: (File) -> T): T {
        val directory = File(context.cacheDir, "local-backup-${UUID.randomUUID()}")
        if (!directory.mkdirs()) throw IOException("无法创建备份临时目录")
        return try { block(directory) } finally { directory.deleteRecursively() }
    }

    private inline fun <T> guarded(message: String, action: () -> T): T = try {
        action()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: IOException) {
        throw error
    } catch (error: SecurityException) {
        throw IOException("未获得文件访问权限，请重新选择文件或存储位置", error)
    } catch (error: Exception) {
        throw IOException("$message：文件损坏、不兼容或存储不可用", error)
    }
}

internal class BackupStore(
    val context: Context,
    val database: RoomDatabase,
    val preferenceNames: () -> Set<String>,
    val preferences: (String) -> SharedPreferences,
    val filesDir: File,
    val scriptsDir: File,
    val rebindPreferences: () -> Unit = {},
) {
    fun assetRoots() = linkedMapOf("fonts" to File(filesDir, "danmaku_fonts"), "wallpapers" to File(filesDir, "wallpaper_cache"), "sources" to scriptsDir)

    companion object {
        fun create(context: Context): BackupStore {
            val app = context.applicationContext
            val directory = File(app.applicationInfo.dataDir, "shared_prefs")
            return BackupStore(app, AppDataManager.get(), {
                directory.listFiles().orEmpty().mapNotNull { file ->
                    when {
                        file.name.endsWith(".xml") -> file.name.removeSuffix(".xml")
                        file.name.endsWith(".xml.bak") -> file.name.removeSuffix(".xml.bak")
                        else -> null
                    }
                }.toSet() + setOf("Hawk2", "crypto.KEY_256", "audio_track_prefs", "local-file-browser", "rand_thunder_id")
            }, { name -> app.getSharedPreferences(name, Context.MODE_PRIVATE) }, app.filesDir,
                File(Environment.getExternalStorageDirectory(), "Koreplay/peekpro_sources"), { Hawk.init(app).build() })
        }
    }
}
