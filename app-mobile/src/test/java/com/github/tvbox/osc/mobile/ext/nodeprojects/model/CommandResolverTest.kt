package com.github.tvbox.osc.mobile.ext.nodeprojects.model

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CommandResolverTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun parsesQuotedEmptyEscapedAndUnicodeArguments() {
        assertEquals(listOf("--title", "中文 标题", "", "a b", "a\"b", "literal $"),
            CommandLine.parseArguments("""--title "中文 标题" '' a\ b "a\"b" 'literal $'"""))
    }

    @Test fun unfinishedQuotesAndEscapesAreActionableErrors() {
        assertThrows(IllegalArgumentException::class.java) { CommandLine.parseArguments("--name 'unfinished") }
        assertThrows(IllegalArgumentException::class.java) { CommandLine.parseArguments("argument\\") }
    }

    @Test fun directNodeScriptPreservesArgumentsAndInjectsPort() {
        val root = temporary.newFolder()
        File(root, "server file.js").writeText("")
        val project = project(root, "node 'server file.js' --title 'hello world'").copy(
            config = ProjectConfig(script = "start", args = listOf("--extra", "a b"), port = 3000))
        val command = CommandResolver.resolve(project)
        assertEquals(CommandKind.NODE, command.kind)
        assertEquals(listOf(File(root, "server file.js").canonicalPath, "--title", "hello world", "--extra", "a b"), command.arguments)
        assertEquals("3000", command.environment["PORT"])
    }

    @Test fun shellConstructsAndLifecycleRemainNpmScripts() {
        val root = temporary.newFolder()
        File(root, "app.js").writeText("")
        listOf("NODE_ENV=production node app.js", "node app.js && echo done", "node app.js | tee output", "node app.js > out", "node app.js \"\$HOME\"")
            .forEach { script -> assertEquals(script, CommandKind.NPM_SCRIPT, CommandResolver.resolve(project(root, script)).kind) }
        val lifecycle = project(root, "node app.js").copy(packageInfo = PackageInfo(exists = true,
            scripts = mapOf("start" to "node app.js", "prestart" to "generate-assets")))
        assertEquals(CommandKind.NPM_SCRIPT, CommandResolver.resolve(lifecycle).kind)
    }

    @Test fun quotedShellCharactersAreLiteralNodeArguments() {
        val root = temporary.newFolder()
        File(root, "app.js").writeText("")
        val command = CommandResolver.resolve(project(root, "node app.js '&&' '\$HOME' '*'"))
        assertEquals(CommandKind.NODE, command.kind)
        assertEquals(listOf("&&", "\$HOME", "*"), command.arguments.drop(1))
    }

    @Test fun customEntryAndCwdStayWithinProject() {
        val root = temporary.newFolder("root")
        File(root, "sub").mkdir()
        File(root, "app.js").writeText("")
        val config = ProjectConfig(entry = "../app.js", cwd = "sub")
        val project = ProjectRecord("test", "test", root.absolutePath, config = config)
        assertEquals(File(root, "app.js").canonicalPath, CommandResolver.resolve(project).arguments.first())
        assertThrows(IllegalArgumentException::class.java) {
            CommandResolver.resolve(project.copy(config = config.copy(entry = "../../outside.js")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            CommandResolver.resolve(project.copy(config = config.copy(cwd = "../")))
        }
    }

    @Test fun customEntryInRootWorkingDirectoryCanBeSavedAndRun() {
        val root = temporary.newFolder()
        val entry = File(root, "server file.js").apply { writeText("") }
        val config = ProjectConfig(entry = entry.name, args = listOf("--title", "hello world"))
        assertEquals(root.canonicalFile, CommandResolver.validateConfiguration(root, config))
        val command = CommandResolver.resolve(ProjectRecord("test", "test", root.absolutePath, config = config))
        assertEquals(CommandKind.NODE, command.kind)
        assertEquals(root.canonicalPath, command.workingDirectory)
        assertEquals(listOf(entry.canonicalPath, "--title", "hello world"), command.arguments)
    }

    @Test fun absentEntryInvalidPortAndUnknownScriptHaveSpecificFailures() {
        val root = temporary.newFolder()
        val project = ProjectRecord("test", "test", root.absolutePath)
        assertTrue(assertThrows(IllegalArgumentException::class.java) { CommandResolver.resolve(project) }.message!!.contains("入口"))
        assertThrows(IllegalArgumentException::class.java) { CommandResolver.resolve(project.copy(config = ProjectConfig(port = 65536))) }
        assertTrue(assertThrows(IllegalArgumentException::class.java) {
            CommandResolver.resolve(project.copy(config = ProjectConfig(script = "missing")))
        }.message!!.contains("missing"))
    }

    @Test fun rejectsUnixWindowsAndBackslashTraversalPaths() {
        val root = temporary.newFolder()
        listOf("../outside", "..\\outside", "/tmp/outside", "C:\\outside", "\\\\server\\share").forEach { path ->
            assertThrows(path, IllegalArgumentException::class.java) { ProjectPaths.resolveWithin(root, path) }
        }
    }

    private fun project(root: File, script: String) = ProjectRecord("test", "test", root.absolutePath,
        packageInfo = PackageInfo(exists = true, scripts = mapOf("start" to script)), config = ProjectConfig(script = "start"))
}
