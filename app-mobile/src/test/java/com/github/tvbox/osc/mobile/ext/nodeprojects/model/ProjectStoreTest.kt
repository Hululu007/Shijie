package com.github.tvbox.osc.mobile.ext.nodeprojects.model

import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.json.JSONObject

class ProjectStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun persistsCompleteConfigurationAndOperationHistoryAcrossInstances() {
        val root = temporary.newFolder()
        val store = ProjectStore(root)
        val record = ProjectRecord("example", "测试项目", store.projectDirectory("example").absolutePath,
            sourceUri = "content://source/tree/project", packageInfo = PackageInfo("test", "1.2.3", "server.js",
                mapOf("start" to "node server.js"), mapOf("express" to "^4"), mapOf("test" to "1"),
                true, null, "server.js", true, listOf("warning")),
            config = ProjectConfig("start", "server.js", listOf("a b", "", "中文"), ".", mapOf("API_KEY" to "test-value"),
                3000, false, true, false, true), dependencyState = DependencyState.INSTALLED,
            runtimeState = RuntimeState.EXITED, createdAt = 1000, lastStartedAt = 2000, lastExitCode = 1,
            lastError = "failure\nstack", taskId = "task", pid = 123, ports = listOf(3000, 3001),
            operationStartedAt = 1900, operationMessage = "exited", installExitCode = 0, installDurationMs = 400)
        store.save(record)
        assertEquals(record, ProjectStore(root).get("example"))
        assertFalse(File(root, "projects.json.tmp").exists())
    }

    @Test fun invalidUpdateCannotDamageExistingRegistry() {
        val root = temporary.newFolder()
        val store = ProjectStore(root)
        val original = ProjectRecord("safe", "safe", store.projectDirectory("safe").absolutePath)
        store.save(original)
        val bytes = File(root, "projects.json").readBytes()
        assertThrows(IllegalArgumentException::class.java) {
            store.update("safe") { it.copy(directory = temporary.root.absolutePath) }
        }
        assertArrayEquals(bytes, File(root, "projects.json").readBytes())
        assertEquals(original, ProjectStore(root).get("safe"))
    }

    @Test fun twoStoreInstancesDoNotLoseConcurrentChanges() {
        val root = temporary.newFolder()
        val a = ProjectStore(root)
        val b = ProjectStore(root)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val futures = (1..20).map { index -> executor.submit {
                val store = if (index % 2 == 0) a else b
                store.save(ProjectRecord("p$index", "p$index", store.projectDirectory("p$index").absolutePath))
            } }
            futures.forEach { it.get(10, TimeUnit.SECONDS) }
            assertEquals(20, ProjectStore(root).list().size)
        } finally { executor.shutdownNow() }
    }

    @Test fun damagedRegistryIsPreservedAndReported() {
        val root = temporary.newFolder()
        val store = ProjectStore(root)
        val damaged = "{broken content"
        File(root, "projects.json").writeText(damaged)
        val failure = assertThrows(IllegalStateException::class.java) { store.list() }
        assertTrue(failure.message!!.contains("原文件已保留"))
        assertEquals(damaged, File(root, "projects.json").readText())
    }

    @Test fun deletingManagedProjectNeverDeletesOriginalDirectory() {
        val source = temporary.newFolder("original")
        File(source, "app.js").writeText("source")
        val store = ProjectStore(temporary.newFolder("storage"))
        val managed = store.projectDirectory("example").apply { mkdirs() }
        File(managed, "app.js").writeText("copy")
        store.save(ProjectRecord("example", "test", managed.absolutePath, sourceUri = source.toURI().toString()))
        store.deleteManagedProject("example")
        assertFalse(managed.exists())
        assertEquals("source", File(source, "app.js").readText())
        assertTrue(store.list().isEmpty())
    }

    @Test fun deletingRunningOrInstallingProjectIsRejected() {
        val store = ProjectStore(temporary.newFolder())
        val directory = store.projectDirectory("active").apply { mkdirs() }
        val record = ProjectRecord("active", "active", directory.absolutePath, runtimeState = RuntimeState.RUNNING)
        store.save(record)
        assertThrows(IllegalArgumentException::class.java) { store.deleteManagedProject("active") }
        store.save(record.copy(runtimeState = RuntimeState.STOPPED, dependencyState = DependencyState.INSTALLING))
        assertThrows(IllegalArgumentException::class.java) { store.deleteManagedProject("active") }
        assertTrue(directory.exists())
    }

    @Test fun unsafeProjectIdCannotReachOutsideManagedRoot() {
        val store = ProjectStore(temporary.newFolder())
        listOf("../outside", "..\\outside", "/absolute", "", ".", "..").forEach { id ->
            assertThrows(IllegalArgumentException::class.java) { store.projectDirectory(id) }
        }
    }

    @Test fun linkedDeletionRemovesOnlyRegistryAndDependencyCleaningStaysInsideOriginalProject() {
        val store = ProjectStore(temporary.newFolder("metadata"))
        val source = temporary.newFolder("source")
        val sibling = temporary.newFolder("sibling")
        File(source, "app.js").writeText("source")
        File(source, "node_modules").mkdir()
        File(source, "node_modules/dependency.js").writeText("dependency")
        File(sibling, "node_modules").mkdir()
        File(sibling, "node_modules/keep.js").writeText("sibling dependency")
        val record = store.registerLinked(ProjectRecord("linked", "source", source.canonicalPath, storageMode = ProjectStorageMode.LINKED))
        store.deleteDependencies(record.id)
        assertFalse(File(source, "node_modules").exists())
        assertEquals("source", File(source, "app.js").readText())
        assertEquals("sibling dependency", File(sibling, "node_modules/keep.js").readText())
        store.deleteManagedProject(record.id)
        assertTrue(source.isDirectory)
        assertEquals("source", File(source, "app.js").readText())
        assertTrue(store.list().isEmpty())
    }

    @Test fun disconnectedLinkedDirectoryRemainsListedAndCanBeRemoved() {
        val store = ProjectStore(temporary.newFolder())
        val missing = File(temporary.root, "offline-volume/project")
        val record = store.registerLinked(ProjectRecord("linked", "offline", missing.absolutePath, storageMode = ProjectStorageMode.LINKED))
        assertEquals(record, ProjectStore(store.root).get(record.id))
        store.deleteManagedProject(record.id)
        assertTrue(store.list().isEmpty())
        assertFalse(missing.exists())
    }

    @Test fun oldRegistryWithoutStorageModeRemainsManagedAndMissingAutoInstallDefaultsOff() {
        val store = ProjectStore(temporary.newFolder())
        val record = store.save(ProjectRecord("old", "old", store.projectDirectory("old").absolutePath))
        val registry = File(store.root, "projects.json")
        val json = JSONObject(registry.readText())
        json.getJSONArray("projects").getJSONObject(0).apply {
            remove("storageMode")
            getJSONObject("config").remove("autoInstall")
        }
        registry.writeText(json.toString())
        val loaded = ProjectStore(store.root).get(record.id)!!
        assertEquals(ProjectStorageMode.MANAGED, loaded.storageMode)
        assertFalse(loaded.config.autoInstall)
    }

    @Test fun ordinaryUpdatesCannotTurnAnOriginalDirectoryIntoADeletableCopy() {
        val store = ProjectStore(temporary.newFolder("metadata"))
        val source = temporary.newFolder("source")
        val linked = store.registerLinked(ProjectRecord("linked", "source", source.absolutePath, storageMode = ProjectStorageMode.LINKED))
        assertThrows(IllegalArgumentException::class.java) {
            store.update(linked.id) { it.copy(directory = store.projectDirectory(linked.id).absolutePath, storageMode = ProjectStorageMode.MANAGED) }
        }
        assertEquals(linked, store.get(linked.id))
    }
}
