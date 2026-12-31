package io.github.xc3qaq.opencodefold.port

import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import org.junit.Assume.assumeFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ContainerPathResolverTest {
    private val isWindows = System.getProperty("os.name").startsWith("Windows")

    @get:Rule
    val tmp = TemporaryFolder()

    private fun setupEnv(): Array<File> {
        val root = tmp.newFolder("ubuntu")
        val docs = tmp.newFolder("docs")
        val sdcard = tmp.newFolder("sdcard")
        return arrayOf(root, docs, sdcard)
    }

    private fun resolver(env: Array<File>, sdcardEnabled: Boolean = true) = ContainerPathResolver(
        rootDir = env[0],
        docsDir = env[1],
        docsVirtualPath = "/data/user/0/test.pkg/files/Documents",
        sdcardDir = env[2],
        sdcardEnabled = sdcardEnabled,
    )

    private fun symlink(link: File, target: String) {
        link.parentFile?.mkdirs()
        Files.createSymbolicLink(link.toPath(), link.toPath().fileSystem.getPath(target))
    }

    @Test
    fun normalizesPathsWithoutEscapingRoot() {
        val env = setupEnv()
        val r = resolver(env)
        assertEquals("/", r.normalize("/"))
        assertEquals("/usr/bin/bash", r.normalize("//usr/./bin/../bin/bash"))
        assertEquals("/etc/passwd", r.normalize("/../../../../etc/passwd"))
        assertEquals(env[0].canonicalFile, r.resolve("/").file)
        assertEquals(File(env[0], "usr/bin").canonicalFile, r.resolve("/usr/bin").file)
    }

    @Test
    fun resolvesAbsoluteAndRelativeLinuxSymlinksInsideContainer() {
        assumeFalse(isWindows)
        val env = setupEnv()
        File(env[0], "usr/bin").mkdirs()
        File(env[0], "usr/bin/mawk").writeText("bin")
        symlink(File(env[0], "etc/alternatives/awk"), "/usr/bin/mawk")
        symlink(File(env[0], "bin"), "usr/bin")
        val r = resolver(env)

        val resolved = r.resolve("/etc/alternatives/awk")
        assertEquals("/usr/bin/mawk", resolved.virtualPath)
        assertEquals(File(env[0], "usr/bin/mawk").canonicalFile, resolved.file)

        val binResolve = r.resolve("/bin/mawk")
        assertEquals("/usr/bin/mawk", binResolve.virtualPath)
        assertEquals(File(env[0], "usr/bin/mawk").canonicalFile, binResolve.file)
    }

    @Test
    fun relativeSymlinkDotDotStaysConfinedToVirtualRoot() {
        assumeFalse(isWindows)
        val env = setupEnv()
        symlink(File(env[0], "sdcard-link"), "sdcard")
        symlink(File(env[2], "escape"), "../etc/passwd")
        File(env[0], "etc").mkdirs()
        File(env[0], "etc/passwd").writeText("rootfs")
        val r = resolver(env)

        assertEquals(env[2].canonicalFile, r.resolve("/sdcard-link").file)
        // 从挂载点 /sdcard 里的符号链接 .. 回到容器根 /etc/passwd，而不是宿主 /etc/passwd
        assertEquals(File(env[0], "etc/passwd").canonicalFile, r.resolve("/sdcard/escape").file)
    }

    @Test
    fun sdcardAndDocumentsBindsMapToHostBackings() {
        val env = setupEnv()
        val r = resolver(env)
        assertEquals(env[2].canonicalFile, r.resolve("/sdcard").file)
        assertEquals(File(env[2], "DCIM/a.jpg").canonicalFile, r.resolve("/sdcard/DCIM/a.jpg").file)
        assertEquals(env[1].canonicalFile, r.resolve("/data/user/0/test.pkg/files/Documents").file)
        assertEquals(File(env[1], "默认项目/a.txt").canonicalFile,
            r.resolve("/data/user/0/test.pkg/files/Documents/默认项目/a.txt").file)

        val noSdcard = resolver(env, sdcardEnabled = false)
        assertEquals(File(env[0], "sdcard").canonicalFile, noSdcard.resolve("/sdcard").file)
    }

    @Test
    fun kernelPseudoFilesystemsAndSymlinkLoopsAreRejected() {
        val env = setupEnv()
        symlink(File(env[0], "loop-a"), "loop-b")
        symlink(File(env[0], "loop-b"), "loop-a")
        val r = resolver(env)
        for (bad in listOf("/proc/version", "/dev/zero", "/sys/kernel", "/loop-a")) {
            try {
                r.resolve(bad)
                fail("Expected rejection for $bad")
            } catch (_: FileNotFoundException) {
            }
        }
        assertTrue(ContainerPathResolver.isKernelPath("/proc"))
        assertTrue(!ContainerPathResolver.isKernelPath("/usr/proc/foo"))
    }
}
