package com.github.tvbox.osc.mobile.ext.nodeprojects.model

import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectLinkWorkerTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun linksOriginalDirectoryWithoutCopyingOrRemovingItsFiles() {
        val source = temporary.newFolder("danmu source")
        File(source, "package.json").writeText("""{"name":"danmu_fixture","scripts":{"start":"node app.js"},"dependencies":{"dep":"1"}}""")
        File(source, "app.js").writeText("source")
        File(source, "node_modules").mkdir()
        File(source, "node_modules/existing.txt").writeText("keep installed dependencies")
        File(source, ".git").mkdir()
        val store = ProjectStore(temporary.newFolder("metadata"))
        val progress = mutableListOf<ImportProgress>()
        val record = ProjectLinkWorker(store).link(source, "content://original", progress::add)
        assertEquals(source.canonicalPath, record.directory)
        assertEquals(ProjectStorageMode.LINKED, record.storageMode)
        assertEquals("start", record.config.script)
        assertFalse(record.config.autoInstall)
        assertEquals(DependencyState.INSTALLED, record.dependencyState)
        assertEquals("keep installed dependencies", File(source, "node_modules/existing.txt").readText())
        assertTrue(File(source, ".git").isDirectory)
        assertTrue(store.projectsRoot.listFiles()!!.isEmpty())
        assertTrue(progress.all { it.filesCopied == 0 && it.bytesCopied == 0L })
        assertEquals(record, ProjectStore(store.root).list().single())
    }

    @Test fun sameCanonicalDirectoryReusesCurrentConfigurationAndTask() {
        val source = temporary.newFolder("source")
        File(source, "index.js").writeText("")
        val store = ProjectStore(temporary.newFolder("metadata"))
        val original = ProjectLinkWorker(store).link(source)
        val running = store.update(original.id) { it.copy(config = it.config.copy(args = listOf("custom")), runtimeState = RuntimeState.RUNNING, taskId = "active") }
        assertEquals(running, ProjectLinkWorker(store).link(File(source, ".")))
        assertEquals(1, store.list().size)
    }

    @Test fun concurrentLinksRegisterTheDirectoryOnlyOnce() {
        val source = temporary.newFolder("source")
        val store = ProjectStore(temporary.newFolder("metadata"))
        val executor = Executors.newFixedThreadPool(2)
        try {
            val futures = (1..2).map { executor.submit<ProjectRecord> { ProjectLinkWorker(ProjectStore(store.root)).link(source) } }
            val records = futures.map { it.get(10, TimeUnit.SECONDS) }
            assertEquals(records[0].id, records[1].id)
            assertEquals(1, store.list().size)
        } finally { executor.shutdownNow() }
    }

    @Test fun missingDirectoryFileAndCancellationNeverRegisterOrCreateProjectCopies() {
        val store = ProjectStore(temporary.newFolder("metadata"))
        val source = temporary.newFolder("source")
        val regularFile = File(source, "entry.js").apply { writeText("keep") }
        assertThrows(IllegalArgumentException::class.java) { ProjectLinkWorker(store).link(File(source, "missing")) }
        assertThrows(IllegalArgumentException::class.java) { ProjectLinkWorker(store).link(regularFile) }
        assertThrows(CancellationException::class.java) { ProjectLinkWorker(store).link(source, isCancelled = { true }) }
        assertEquals("keep", regularFile.readText())
        assertTrue(store.list().isEmpty())
        assertTrue(store.projectsRoot.listFiles()!!.isEmpty())
    }

    @Test fun migrationPreservesIdConfigurationAndBothDirectoriesWhileDisablingAutomaticInstall() {
        val source = temporary.newFolder("original")
        File(source, "package.json").writeText("""{"name":"original","dependencies":{"dep":"1"}}""")
        val store = ProjectStore(temporary.newFolder("metadata"))
        val copy = store.projectDirectory("old").apply { mkdirs() }
        File(copy, "keep.txt").writeText("old copy")
        val config = ProjectConfig(script = "dev", args = listOf("--flag"), env = mapOf("TEST" to "1"), autoInstall = true)
        store.save(ProjectRecord("old", "old name", copy.absolutePath, sourceUri = "content://original", config = config))
        val migrated = ProjectLinkWorker(store).migrate("old", source)
        assertEquals("old", migrated.id)
        assertEquals(source.canonicalPath, migrated.directory)
        assertEquals(ProjectStorageMode.LINKED, migrated.storageMode)
        assertEquals(config.copy(autoInstall = false), migrated.config)
        assertEquals(DependencyState.MISSING, migrated.dependencyState)
        assertEquals("old copy", File(copy, "keep.txt").readText())
        store.deleteManagedProject("old")
        assertTrue(source.isDirectory)
        assertTrue(copy.isDirectory)
    }

    @Test fun unsuccessfulMigrationPreservesOriginalRecordAndCopy() {
        val store = ProjectStore(temporary.newFolder("metadata"))
        val copy = store.projectDirectory("old").apply { mkdirs() }
        val original = store.save(ProjectRecord("old", "old", copy.absolutePath))
        assertThrows(IllegalArgumentException::class.java) { ProjectLinkWorker(store).migrate("old", File(temporary.root, "missing")) }
        assertEquals(original, store.get("old"))
        assertTrue(copy.isDirectory)
    }
}
