package com.github.tvbox.osc.mobile.ext.nodeprojects.model

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectImporterTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun importsManagedCopyWithProgressAndExcludesDependenciesAndCachesAtAnyDepth() {
        val store = ProjectStore(temporary.newFolder())
        val source = folder("source",
            file("package.json", """{"name":"danmu_fixture","scripts":{"start":"node app.js"},"dependencies":{"dep":"1"}}"""),
            file("app.js", "console.log('test')"),
            folder(".git", file("config", "secret")), folder("node_modules", file("large", "ignored")),
            folder("nested", folder(".cache", file("data", "ignored")), file("keep.js", "keep")))
        val progress = mutableListOf<ImportProgress>()
        val record = ProjectImportWorker(store).import(source, "content://source", progress::add)
        val root = File(record.directory)
        assertEquals("danmu_fixture", record.name)
        assertEquals("start", record.config.script)
        assertEquals(DependencyState.MISSING, record.dependencyState)
        assertEquals("console.log('test')", File(root, "app.js").readText())
        assertFalse(File(root, ".git").exists())
        assertFalse(File(root, "node_modules").exists())
        assertFalse(File(root, "nested/.cache").exists())
        assertTrue(File(root, "nested/keep.js").exists())
        assertEquals(3, progress.last().filesCopied)
        assertTrue(progress.last().bytesCopied > 0)
        assertEquals("导入完成", progress.last().stage)
        assertEquals(record, store.list().single())
    }

    @Test fun cancelRemovesPartialCopyAndAllowsRetry() {
        val store = ProjectStore(temporary.newFolder())
        val source = folder("source", file("first.js", "first"), file("second.js", "second"))
        var cancelled = false
        assertThrows(CancellationException::class.java) {
            ProjectImportWorker(store).import(source, onProgress = { if (it.filesCopied == 1) cancelled = true }, isCancelled = { cancelled })
        }
        assertTrue(store.list().isEmpty())
        assertTrue(store.projectsRoot.listFiles()!!.isEmpty())
        assertTrue(File(store.root, "imports").listFiles()!!.isEmpty())
        val record = ProjectImportWorker(store).import(source)
        assertTrue(File(record.directory, "second.js").exists())
    }

    @Test fun unsafeProviderNameAndIoFailureAreSpecificAndTransactional() {
        val store = ProjectStore(temporary.newFolder())
        val unsafe = folder("source", file("../escape", "content"))
        assertTrue(assertThrows(IOException::class.java) { ProjectImportWorker(store).import(unsafe) }.message!!.contains("文件名无效"))
        val unreadable = object : ProjectSource {
            override val name = "unreadable.js"
            override val isDirectory = false
            override fun children() = emptyList<ProjectSource>()
            override fun open(): InputStream = throw IOException("provider access denied")
        }
        val failure = assertThrows(IOException::class.java) { ProjectImportWorker(store).import(folder("source", unreadable)) }
        assertTrue(failure.message!!.contains("unreadable.js"))
        assertTrue(failure.message!!.contains("provider access denied"))
        assertTrue(store.list().isEmpty())
        assertTrue(store.projectsRoot.listFiles()!!.isEmpty())
    }

    @Test fun repeatedImportsKeepSeparateCopies() {
        val store = ProjectStore(temporary.newFolder())
        val source = folder("same-name", file("index.js", "test"))
        val first = ProjectImportWorker(store).import(source)
        val second = ProjectImportWorker(store).import(source)
        assertEquals(first.name, second.name)
        assertNotEquals(first.id, second.id)
        assertNotEquals(first.directory, second.directory)
        assertEquals(2, store.list().size)
    }

    private fun folder(name: String, vararg children: ProjectSource): ProjectSource = object : ProjectSource {
        override val name = name
        override val isDirectory = true
        override fun children() = children.toList()
        override fun open(): InputStream = throw IOException("directory")
    }

    private fun file(name: String, content: String): ProjectSource = object : ProjectSource {
        override val name = name
        override val isDirectory = false
        override fun children() = emptyList<ProjectSource>()
        override fun open(): InputStream = ByteArrayInputStream(content.toByteArray(Charsets.UTF_8))
    }
}
