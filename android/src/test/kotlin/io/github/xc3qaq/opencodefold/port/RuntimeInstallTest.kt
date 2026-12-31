package io.github.xc3qaq.opencodefold.port

import android.app.Application
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild
import java.io.RandomAccessFile

internal fun Application.installRuntime() {
    for (path in listOf("usr/bin/bash", "usr/bin/git", "usr/local/bin/rg", "usr/local/bin/opencode")) {
        val file = filesDir.resolve("ubuntu/$path")
        file.parentFile!!.mkdirs()
        file.writeText("old")
    }
    val editor = getSharedPreferences("runtime-hashes", 0).edit()
    RuntimeInstall(this).hashes.forEach { (name, hash) -> editor.putString(name, hash) }
    editor.commit()
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RuntimeInstallTest {
    private val app = RuntimeEnvironment.getApplication()
    private val cli = app.filesDir.resolve("ubuntu/usr/local/bin/opencode")
    private val prefs = app.getSharedPreferences("runtime-hashes", 0)
    private val part = app.assets.open("runtime.json").bufferedReader().use {
        val parts = JSONArray(it.readText())
        (0 until parts.length()).map { i -> parts.getJSONObject(i) }.single { item -> item.getString("name") == "cli.tgz" }
    }

    @Test fun onlyChangedHashesAreSelectedRegardlessOfMirror() {
        app.installRuntime()
        val runtime = RuntimeInstall(app)
        assertFalse(runtime.needsUpdate)
        runtime.mirror = true
        RuntimeInstall(app).install({ _, message -> error(message) })
        for ((name, hash) in runtime.hashes) {
            prefs.edit().putString(name, "old").commit()
            assertTrue(runtime.needsUpdate)
            assertEquals(listOf(name), RuntimeInstall(app).pending())
            prefs.edit().putString(name, hash).commit()
        }
        cli.delete()
        assertEquals(listOf("cli.tgz"), runtime.pending())
    }

    @Test fun updateRowsCompareInstalledAndTargetVersions() {
        app.installRuntime()
        val runtime = RuntimeInstall(app)
        val changes = listOf("cli.tgz")
        fun comparison() = runtime.updateRows(changes).first().second
        prefs.edit().putString("cli.tgz", "old").commit()
        assertEquals("未记录 → ${runtime.cliVersion}", comparison())
        prefs.edit().putString("version.cli.tgz", "2.6.0").commit()
        assertEquals("2.6.0 → ${runtime.cliVersion}", comparison())
        prefs.edit().putString("version.cli.tgz", runtime.cliVersion).commit()
        assertEquals("${runtime.cliVersion} → ${runtime.cliVersion}", comparison())
        cli.delete()
        assertEquals("未安装 → ${runtime.cliVersion}", comparison())
    }

    @Test fun matchingArchivesRestoreFullVersionsWithoutChangingOldReceipts() {
        app.installRuntime()
        prefs.edit().putString("version.ubuntu.gz", "24.04").putString("version.git.deb", "2.43.0")
            .putString("cli.tgz", "old").putString("version.cli.tgz", "2.6.0").commit()
        assertEquals(listOf("cli.tgz"), RuntimeInstall(app).pending())
        assertEquals("24.04.5", prefs.getString("version.ubuntu.gz", null))
        assertEquals("2.43.0-1ubuntu7", prefs.getString("version.git.deb", null))
        assertEquals("2.6.0", prefs.getString("version.cli.tgz", null))
    }

    @Test fun noDownloadOrExtractionBeforeConsent() {
        app.installRuntime()
        prefs.edit().putString("cli.tgz", "old").commit()
        ShadowBuild.setSupportedAbis(arrayOf("arm64-v8a"))
        val steps = mutableListOf<String>()
        val result = runCatching {
            RuntimeInstall(app).install({ _, message -> steps.add(message) }, isCancelled = { true })
        }
        assertEquals(listOf("cli.tgz"), result.getOrThrow())
        assertTrue(steps.isEmpty())
        assertFalse(app.filesDir.resolve("runtime-download").exists())
        assertEquals("old", cli.readText())
    }

    @Test fun confirmationIsBoundToTheComponentHashAndSurvivesRestart() {
        app.installRuntime()
        ShadowBuild.setSupportedAbis(arrayOf("arm64-v8a"))
        prefs.edit().putString("cli.tgz", "old").putString("confirmed.cli.tgz", "older").commit()
        val runtime = RuntimeInstall(app)
        val changes = runtime.install({ _, message -> error(message) })
        assertEquals(listOf("cli.tgz"), changes)
        assertEquals("OpenCode", runtime.updateRows(changes).first().first)
        runtime.confirm(changes)
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            RuntimeInstall(app).install({ _, _ -> }, isCancelled = { true })
        }
    }

    @Test fun unmarkedOldInstallVerifiesOnlyCliAndKeepsOldFilesOnFailure() {
        ShadowBuild.setSupportedAbis(arrayOf("arm64-v8a"))
        app.installRuntime()
        prefs.edit().remove("cli.tgz").commit()
        val project = app.filesDir.resolve("ubuntu/workspace/project")
        project.parentFile!!.mkdirs()
        project.writeText("keep")
        val download = app.filesDir.resolve("runtime-download").apply { mkdirs() }
        val archive = download.resolve("cli.tgz")
        RandomAccessFile(archive, "rw").use { it.setLength(part.getLong("size")) }
        download.resolve("cli.tgz.sha").writeText(part.getString("sha256"))
        RuntimeInstall(app).confirm(listOf("cli.tgz"))
        val error = assertThrows(IllegalStateException::class.java) {
            RuntimeInstall(app).install({ _, message -> assertFalse(message.contains("连接")) })
        }
        assertTrue(error.message.orEmpty().contains("OpenCode 校验失败"))
        assertFalse(archive.exists())
        assertFalse(prefs.contains("cli.tgz"))
        assertEquals("old", cli.readText())
        assertEquals("keep", project.readText())
    }

    @Test fun interruptedMergeFinishesBeforeLegacyDetectionWithoutDownloadingAgain() {
        app.installRuntime()
        val runtime = RuntimeInstall(app)
        val hash = runtime.hashes.getValue("git.deb")
        val pending = app.filesDir.resolve("runtime-update/git.deb.$hash")
        val remaining = pending.resolve("usr/lib/git-core/git-add")
        remaining.parentFile!!.mkdirs()
        remaining.writeText("remaining")
        val git = app.filesDir.resolve("ubuntu/usr/bin/git")
        git.writeText("already moved")
        prefs.edit().remove("git.deb").commit()
        assertTrue(runtime.needsUpdate)
        val steps = mutableListOf<String>()
        runtime.install({ _, message -> steps.add(message) })
        assertTrue(steps.any { it.contains("恢复") })
        assertEquals("remaining", app.filesDir.resolve("ubuntu/usr/lib/git-core/git-add").readText())
        assertEquals("already moved", git.readText())
        assertFalse(pending.exists())
        assertEquals(hash, prefs.getString("git.deb", null))
        RuntimeInstall(app).install({ _, message -> error(message) })
    }

    @Test fun interruptedOlderApkDoesNotMarkNewVersionInstalled() {
        app.installRuntime()
        ShadowBuild.setSupportedAbis(arrayOf("arm64-v8a"))
        val previous = "a".repeat(64)
        val pending = app.filesDir.resolve("runtime-update/cli.tgz.$previous")
        val staged = pending.resolve("usr/local/bin/opencode")
        staged.parentFile!!.mkdirs()
        staged.writeText("previous")
        val runtime = RuntimeInstall(app)
        assertTrue(runtime.needsUpdate)
        assertEquals(listOf("cli.tgz"), runtime.install({ _, _ -> }))
        assertEquals("previous", cli.readText())
        assertEquals(previous, prefs.getString("cli.tgz", null))
        assertEquals(listOf("cli.tgz"), runtime.pending())
    }
}
