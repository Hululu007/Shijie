package com.github.tvbox.osc.mobile.ext.nodeprojects.model

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalDocumentDirectoryTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun resolvesPrimaryPathsWithSpacesAndMountedUuidVolumes() {
        val primary = temporary.newFolder("primary")
        val sd = temporary.newFolder("sd")
        assertEquals(File(primary, "Pictures/WeiXin/danmu_api-main (5)/danmu_api-main").canonicalFile,
            LocalDocumentDirectory.resolve(LocalDocumentDirectory.EXTERNAL_STORAGE,
                "primary:Pictures/WeiXin/danmu_api-main (5)/danmu_api-main", primary))
        assertEquals(File(sd, "project").canonicalFile, LocalDocumentDirectory.resolve(LocalDocumentDirectory.EXTERNAL_STORAGE,
            "ABCD-1234:project", primary, mapOf("abcd-1234" to sd)))
        assertEquals(primary.canonicalFile, LocalDocumentDirectory.resolve(LocalDocumentDirectory.EXTERNAL_STORAGE, "primary:", primary))
    }

    @Test fun resolvesOnlyExplicitDownloadsPathsOrProviderData() {
        val primary = temporary.newFolder()
        val project = File(primary, "Download/project")
        assertEquals(File(primary, "Download").canonicalFile, LocalDocumentDirectory.resolve(LocalDocumentDirectory.DOWNLOADS, "downloads", primary))
        assertEquals(project.canonicalFile, LocalDocumentDirectory.resolve(LocalDocumentDirectory.DOWNLOADS, "raw:${project.absolutePath}", primary))
        listOf("msd:42", "msf:42", "42").forEach { id ->
            assertEquals(project.canonicalFile, LocalDocumentDirectory.resolve(LocalDocumentDirectory.DOWNLOADS, id, primary) {
                assertEquals(id, it)
                project.absolutePath
            })
        }
    }

    @Test fun unknownProvidersOpaqueDownloadsAndUnavailableVolumesAreActionableFailures() {
        val primary = temporary.newFolder()
        val unknown = assertThrows(IllegalArgumentException::class.java) {
            LocalDocumentDirectory.resolve("cloud.provider", "primary:project", primary) { fail("unknown provider must not be queried"); null }
        }
        assertTrue(unknown.message!!.contains("不会复制"))
        assertTrue(assertThrows(IllegalArgumentException::class.java) {
            LocalDocumentDirectory.resolve(LocalDocumentDirectory.DOWNLOADS, "msd:42", primary)
        }.message!!.contains("内部存储"))
        assertThrows(IllegalArgumentException::class.java) { LocalDocumentDirectory.resolve(LocalDocumentDirectory.DOWNLOADS, "opaque:project", primary) }
        assertThrows(IllegalArgumentException::class.java) { LocalDocumentDirectory.resolve(LocalDocumentDirectory.EXTERNAL_STORAGE, "MISSING:project", primary) }
    }

    @Test fun providerPathsCannotTraverseVolumesOrUseRelativeData() {
        val primary = temporary.newFolder()
        listOf("primary:../outside", "primary:..\\outside", "primary:/absolute", "primary:C:\\absolute").forEach { id ->
            assertThrows(id, IllegalArgumentException::class.java) { LocalDocumentDirectory.resolve(LocalDocumentDirectory.EXTERNAL_STORAGE, id, primary) }
        }
        assertThrows(IllegalArgumentException::class.java) { LocalDocumentDirectory.resolve(LocalDocumentDirectory.DOWNLOADS, "raw:relative", primary) }
        assertThrows(IllegalArgumentException::class.java) { LocalDocumentDirectory.resolve(LocalDocumentDirectory.DOWNLOADS, "msd:42", primary) { "relative" } }
    }
}
