package io.github.xc3qaq.opencodefold.port

import android.app.Application
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 35], application = Application::class)
class DeviceSettingsTest {
    @Test fun switchesAreGlobalIndependentAndCheckedOnEveryCall() {
        val context = RuntimeEnvironment.getApplication()
        val existingSession = DeviceShell(context)
        assertTrue(existingSession.enabled().isEmpty())
        val settings = DeviceShell(context)
        for (tool in DeviceTool.entries) {
            settings.set(tool, true)
            assertEquals(setOf(tool), DeviceShell(context).enabled())
            assertEquals(setOf(tool), existingSession.enabled())
            settings.set(tool, false)
            assertThrows(IllegalStateException::class.java) { existingSession.execute(tool, "id") }
        }
    }
}
