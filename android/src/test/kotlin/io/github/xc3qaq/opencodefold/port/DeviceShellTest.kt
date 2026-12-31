package io.github.xc3qaq.opencodefold.port

import org.junit.Assert.*
import org.junit.Test

class DeviceShellTest {
    @Test fun unavailableToolsCannotBeEnabledButCanAlwaysBeTurnedOff() {
        for (state in listOf(ToolAccess.NoService, ToolAccess.NoSu, ToolAccess.Denied,
            ToolAccess.Unknown, ToolAccess.Checking)) {
            assertFalse(state.canToggle(false))
            assertTrue(state.canToggle(true))
        }
        assertTrue(ToolAccess.Request.canToggle(false))
        assertTrue(ToolAccess.Ready.canToggle(false))
    }

    @Test fun shizukuUsesItsActualIdentity() {
        assertEquals(ToolAccess.Unknown, shizukuAccess(-1))
        assertEquals(ToolAccess.Ready, shizukuAccess(0))
        assertEquals(ToolAccess.Ready, shizukuAccess(2000))
    }

    @Test fun onlyRootShizukuShowsThePrivilegeNotice() {
        assertNull(shizukuNotice(-1, true))
        assertNull(shizukuNotice(2000, true))
        assertTrue(shizukuNotice(0, false)!!.contains("开启后"))
        assertTrue(shizukuNotice(0, true)!!.contains("智能体可通过 Shizuku 使用 Root 权限"))
    }

    @Test fun closedOrUnknownRequestsAreRejected() {
        for (tool in DeviceTool.entries) {
            assertThrows(IllegalStateException::class.java) { tool.checkAccess(emptySet(), 2000) }
            for (invalid in listOf("", " \n", "a\u0000b", "x".repeat(32769))) {
                assertThrows(IllegalArgumentException::class.java) { validateCommand(invalid) }
            }
        }
        assertThrows(IllegalArgumentException::class.java) { DeviceTool.valueOf("UNKNOWN") }
    }

    @Test fun actualShizukuIdentityMustBeAllowed() {
        val shizuku = DeviceTool.SHIZUKU
        val onlyShizuku = setOf(shizuku)
        val both = onlyShizuku + DeviceTool.ROOT
        for (uid in listOf(-1, 1000, 10001)) {
            assertThrows(IllegalStateException::class.java) { shizuku.checkAccess(onlyShizuku, uid) }
        }
        assertThrows(IllegalStateException::class.java) { shizuku.checkAccess(setOf(DeviceTool.ROOT), 0) }
        shizuku.checkAccess(both, 0)
        shizuku.checkAccess(onlyShizuku, 0)
        assertThrows(IllegalStateException::class.java) { DeviceTool.ROOT.checkAccess(onlyShizuku) }
        shizuku.checkAccess(onlyShizuku, 2000)
        DeviceTool.ROOT.checkAccess(setOf(DeviceTool.ROOT))
        DeviceTool.SHELL.checkAccess(setOf(DeviceTool.SHELL))
    }

    @Test fun capturesExitStatusAndBoundsOutput() {
        val result = runShell(ProcessBuilder("sh", "-c", "echo out; echo err >&2; exit 7"))
        assertTrue(result.contains("out\nerr"))
        assertTrue(result.contains("7"))
        val long = runShell(ProcessBuilder("sh", "-c", "yes x | head -c 1000000"))
        assertTrue(long.length < 70000)
        assertTrue(long.contains("截断"))
    }

    @Test fun stalledProcessTimesOut() {
        assertThrows(java.util.concurrent.TimeoutException::class.java) {
            runShell(ProcessBuilder("sleep", "30"), 100)
        }
    }
}
