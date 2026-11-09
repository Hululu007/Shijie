package com.github.tvbox.osc.mobile.ext.nodeprojects.model

import com.github.tvbox.osc.mobile.node.projects.api.RuntimeResult
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectTaskStateTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun savingConfigurationWhileRunningKeepsTheLiveTaskAndItsStatus() {
        val store = ProjectStore(temporary.newFolder())
        val directory = store.projectDirectory("project").apply { mkdirs() }
        val running = record().copy(directory = directory.path, runtimeState = RuntimeState.RUNNING,
            pid = 123, ports = listOf(3000), operationStartedAt = 1000, operationMessage = "服务已启动，端口 3000")
        store.save(running)
        val config = ProjectConfig(script = "next", port = 4000, env = mapOf("MODE" to "next"))
        store.update("project") { ProjectTaskState.saveConfiguration(it, config) }
        val saved = ProjectStore(store.root).get("project")!!
        assertEquals(running.copy(config = config), saved)
    }

    @Test fun invalidConfigurationIsRejectedWithoutDamagingRunningState() {
        val store = ProjectStore(temporary.newFolder())
        val directory = store.projectDirectory("project").apply { mkdirs() }
        val running = record().copy(directory = directory.path, runtimeState = RuntimeState.RUNNING)
        store.save(running)
        listOf(ProjectConfig(cwd = ".."), ProjectConfig(entry = "../outside.js"),
            ProjectConfig(entry = "/outside.js"), ProjectConfig(entry = "C:\\outside.js"),
            ProjectConfig(env = mapOf("BAD-NAME" to "value")), ProjectConfig(env = mapOf("NAME" to "bad\u0000value")),
            ProjectConfig(args = listOf("bad\u0000value")), ProjectConfig(port = 0)).forEach { config ->
            assertThrows(IllegalArgumentException::class.java) {
                store.update("project") { ProjectTaskState.saveConfiguration(it, config) }
            }
            assertEquals(running, store.get("project"))
        }
    }

    @Test fun savingAfterDeletionCannotRecreateTheProject() {
        val store = ProjectStore(temporary.newFolder())
        val directory = store.projectDirectory("project").apply { mkdirs() }
        store.save(record().copy(directory = directory.path, runtimeState = RuntimeState.STOPPED))
        store.deleteManagedProject("project")
        assertThrows(IllegalArgumentException::class.java) {
            store.update("project") { ProjectTaskState.saveConfiguration(it, ProjectConfig(port = 4000)) }
        }
        assertTrue(store.list().isEmpty())
        assertFalse(directory.exists())
    }

    @Test fun completedInstallRefreshesNewLockfileWithoutLosingASavedConfiguration() {
        val root = temporary.newFolder()
        File(root, "package.json").writeText("""{"name":"before","dependencies":{"example":"1"}}""")
        val before = PackageInspector.inspect(root)
        assertFalse(before.hasLockfile)
        val newConfig = ProjectConfig(script = "test", port = 4000)
        val installing = record().copy(directory = root.path, packageInfo = before, config = newConfig,
            runtimeState = RuntimeState.PREPARING, dependencyState = DependencyState.INSTALLING)
        File(root, "package-lock.json").writeText("{}")
        File(root, "package.json").writeText("""{"name":"after","scripts":{"test":"node test.js"},"dependencies":{"example":"1"}}""")
        val finished = ProjectTaskState.completeInstall(installing, RuntimeResult("task", 123, 0, 300),
            "install", PackageInspector.inspect(root))
        assertTrue(finished.packageInfo.hasLockfile)
        assertEquals("after", finished.name)
        assertEquals("node test.js", finished.packageInfo.scripts["test"])
        assertEquals(newConfig, finished.config)
        assertEquals(RuntimeState.PREPARING, finished.runtimeState)
        assertEquals(DependencyState.INSTALLED, finished.dependencyState)
    }

    @Test fun failedAutomaticInstallEndsStartupAndPreservesOriginalError() {
        val record = record().copy(runtimeState = RuntimeState.PREPARING,
            dependencyState = DependencyState.INSTALLING, lastError = "npm ERR! ERESOLVE conflict")
        val result = RuntimeResult("task", 123, 1, 3500)
        val finished = ProjectTaskState.completeInstall(record, result, "ci")
        assertEquals(RuntimeState.FAILED, finished.runtimeState)
        assertEquals(DependencyState.FAILED, finished.dependencyState)
        assertEquals("npm ERR! ERESOLVE conflict", finished.lastError)
        assertEquals(1, finished.installExitCode)
        assertEquals(3500L, finished.installDurationMs)
        assertNull(finished.taskId)
    }

    @Test fun successfulAutomaticInstallLeavesStartupPreparing() {
        val record = record().copy(runtimeState = RuntimeState.PREPARING, dependencyState = DependencyState.INSTALLING)
        val finished = ProjectTaskState.completeInstall(record, RuntimeResult("task", 123, 0, 300), "install")
        assertEquals(RuntimeState.PREPARING, finished.runtimeState)
        assertEquals(DependencyState.INSTALLED, finished.dependencyState)
        assertNull(finished.lastError)
    }

    @Test fun stoppingAnInstallRecordsCancellationAndDuration() {
        val record = record().copy(runtimeState = RuntimeState.STOPPING, dependencyState = DependencyState.INSTALLING,
            operationStartedAt = 1000, pid = 123, ports = listOf(3000))
        val stopped = ProjectTaskState.stopped(record, 4500)
        assertEquals(RuntimeState.STOPPED, stopped.runtimeState)
        assertEquals(DependencyState.FAILED, stopped.dependencyState)
        assertEquals(3500L, stopped.installDurationMs)
        assertTrue(stopped.lastError!!.contains("取消"))
        assertNull(stopped.taskId)
        assertNull(stopped.pid)
        assertTrue(stopped.ports.isEmpty())
    }

    @Test fun runFailureKeepsActualErrorWhenExitHasOnlyAnExitCode() {
        val record = record().copy(runtimeState = RuntimeState.RUNNING, lastError = "Error: listen EADDRINUSE")
        val finished = ProjectTaskState.completeRun(record, RuntimeResult("task", 123, 1, 200))
        assertEquals(RuntimeState.EXITED, finished.runtimeState)
        assertEquals("Error: listen EADDRINUSE", finished.lastError)
        assertEquals(1, finished.lastExitCode)
    }

    @Test fun staleResultDoesNotStopOrRewriteANewerTask() {
        val record = record().copy(taskId = "new-task", runtimeState = RuntimeState.RUNNING)
        val stale = RuntimeResult("task", 123, 1, 200)
        assertEquals(record, ProjectTaskState.completeRun(record, stale))
        assertEquals(record, ProjectTaskState.completeInstall(record, stale, "install", PackageInfo(name = "stale", hasLockfile = true)))
    }

    @Test fun normalExitAndExplicitStopAreNotReportedAsCrashes() {
        val normal = RuntimeResult("task", 123, 0, 500)
        val stopped = RuntimeResult("task", 123, 143, 500, stopped = true)
        assertFalse(ProjectTaskState.failed(normal))
        assertFalse(ProjectTaskState.failed(stopped))
        assertEquals(RuntimeState.STOPPED, ProjectTaskState.completeRun(record(), normal).runtimeState)
        assertEquals(RuntimeState.STOPPED, ProjectTaskState.completeRun(record(), stopped).runtimeState)
    }

    @Test fun timeoutIsDistinguishedFromProcessFailure() {
        val result = RuntimeResult("task", 123, null, 30_000, timedOut = true, error = "no service port")
        assertEquals(RuntimeState.TIMED_OUT, ProjectTaskState.completeRun(record(), result).runtimeState)
        assertTrue(ProjectTaskState.failed(result))
    }

    @Test fun oversizedLogRetainsErrorHeaderAndTailWithVisibleTruncation() {
        val original = "Error header\n" + "x".repeat(40_000) + "\nlast stack frame"
        val bounded = ProjectTaskState.boundedLog(original)
        assertEquals(32_768, bounded.length)
        assertTrue(bounded.startsWith("Error header"))
        assertTrue(bounded.endsWith("last stack frame"))
        assertTrue(bounded.contains("已截断"))
    }

    private fun record() = ProjectRecord("project", "project", "/managed/project", taskId = "task", runtimeState = RuntimeState.STARTING)
}
