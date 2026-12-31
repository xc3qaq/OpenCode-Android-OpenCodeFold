package io.github.xc3qaq.opencodefold.port

import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RuntimeFilesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root by lazy { tmp.newFolder("ubuntu") }
    private val stage by lazy { tmp.newFolder("stage") }

    private fun File.put(path: String, text: String) = resolve(path).apply {
        parentFile!!.mkdirs()
        writeText(text)
    }

    @Test fun ubuntuReplacesProgramsAndReleaseFilesButKeepsUserState() {
        val keep = listOf("root/.bashrc", "home/user/file", "etc/resolv.conf", "var/lib/dpkg/status", "workspace/project")
        val update = listOf("usr/bin/bash", "usr/lib/os-release", "etc/cloud/build.info", "etc/lsb-release")
        for (path in keep + update) {
            root.put(path, "old")
            stage.put(path, "new")
        }
        stage.put("etc/new.conf", "default")
        Files.createSymbolicLink(stage.resolve("bin").toPath(), File("usr/bin").toPath())
        Files.createSymbolicLink(stage.resolve("etc/os-release").toPath(), File("../usr/lib/os-release").toPath())
        root.put("etc/os-release", "old")

        mergeRuntimeFiles(stage, root, ubuntu = true)

        for (path in keep) assertEquals(path, "old", root.resolve(path).readText())
        for (path in update) assertEquals(path, "new", root.resolve(path).readText())
        assertEquals("default", root.resolve("etc/new.conf").readText())
        assertTrue(Files.isSymbolicLink(root.resolve("bin").toPath()))
        assertEquals("new", root.resolve("bin/bash").readText())
        assertEquals("new", root.resolve("etc/os-release").readText())
    }

    @Test fun otherComponentsReplaceLeavesWithoutFollowingLinks() {
        val outside = tmp.newFolder("outside")
        val original = outside.put("git", "keep")
        root.resolve("usr/bin").mkdirs()
        Files.createSymbolicLink(root.resolve("usr/bin/git").toPath(), original.toPath())
        stage.put("usr/bin/git", "new")
        Files.createSymbolicLink(stage.resolve("other").toPath(), outside.toPath())
        root.put("etc/certs", "old")
        stage.put("etc/certs", "new")

        mergeRuntimeFiles(stage, root, ubuntu = false)

        assertEquals("keep", original.readText())
        assertEquals("new", root.resolve("usr/bin/git").readText())
        assertEquals("new", root.resolve("etc/certs").readText())
        assertEquals(outside.toPath(), Files.readSymbolicLink(root.resolve("other").toPath()))
    }

    @Test fun refusesToWriteThroughParentSymlink() {
        val outside = tmp.newFolder("outside")
        root.resolve("usr").mkdirs()
        Files.createSymbolicLink(root.resolve("usr/bin").toPath(), outside.toPath())
        stage.put("usr/bin/git", "new")
        assertThrows(IOException::class.java) { mergeRuntimeFiles(stage, root, ubuntu = false) }
        assertFalse(outside.resolve("git").exists())
    }

    @Test fun fileCannotReplaceUserDirectory() {
        val file = root.put("usr/bin/git/project", "keep")
        stage.put("usr/bin/git", "new")
        assertThrows(IOException::class.java) { mergeRuntimeFiles(stage, root, ubuntu = false) }
        assertEquals("keep", file.readText())
    }
}
