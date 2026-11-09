package com.github.tvbox.osc.mobile.ext.nodeprojects.model

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PackageInspectorTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun readsPackageFieldsAndResolvesMainBeforeFallbacks() {
        val root = temporary.newFolder("project")
        File(root, "index.js").writeText("")
        File(root, "lib").mkdir()
        File(root, "lib/server.mjs").writeText("")
        File(root, "package-lock.json").writeText("{}")
        File(root, "package.json").writeText("""{
            "name":"example", "version":"1.2.3", "main":"lib/server.mjs",
            "scripts":{"start":"node lib/server.mjs","build":"build-tool"},
            "dependencies":{"server":"^1"},"devDependencies":{"builder":"^2"}
        }""")
        val info = PackageInspector.inspect(root)
        assertEquals("example", info.name)
        assertEquals("1.2.3", info.version)
        assertEquals("lib/server.mjs", info.detectedEntry)
        assertEquals("build-tool", info.scripts["build"])
        assertEquals("^1", info.dependencies["server"])
        assertEquals("^2", info.devDependencies["builder"])
        assertTrue(info.hasDependencies)
        assertTrue(info.hasLockfile)
        assertNull(info.parseError)
    }

    @Test fun absentPackageUsesDocumentedFallbackOrder() {
        val root = temporary.newFolder()
        File(root, "server.cjs").writeText("")
        File(root, "index.mjs").writeText("")
        File(root, "app.js").writeText("")
        val info = PackageInspector.inspect(root)
        assertFalse(info.exists)
        assertEquals("index.mjs", info.detectedEntry)
    }

    @Test fun malformedPackageRetainsSpecificErrorAndFallback() {
        val root = temporary.newFolder()
        File(root, "package.json").writeText("{ invalid json")
        File(root, "server.js").writeText("")
        val info = PackageInspector.inspect(root)
        assertTrue(info.exists)
        assertTrue(info.parseError!!.contains("package.json"))
        assertEquals("server.js", info.detectedEntry)
    }

    @Test fun mainCannotEscapeProjectEvenWhenTargetExists() {
        val root = temporary.newFolder("project")
        temporary.newFile("outside.js")
        File(root, "package.json").writeText("""{"main":"../outside.js"}""")
        File(root, "index.cjs").writeText("")
        val info = PackageInspector.inspect(root)
        assertEquals("index.cjs", info.detectedEntry)
        assertTrue(info.warnings.any { it.contains("超出项目") })
    }

    @Test fun nonStringScriptIsReportedInsteadOfCoerced() {
        val root = temporary.newFolder()
        File(root, "package.json").writeText("""{"scripts":{"start":17}}""")
        assertTrue(PackageInspector.inspect(root).parseError!!.contains("scripts.start"))
    }

    @Test fun supportsExtensionlessMainAndUtf8Bom() {
        val root = temporary.newFolder()
        File(root, "package.json").writeText("\uFEFF" + """{"main":"server"}""")
        File(root, "server.js").writeText("")
        assertEquals("server.js", PackageInspector.inspect(root).detectedEntry)
    }
}
