package io.github.xc3qaq.opencodefold.port

import android.app.Application
import android.provider.DocumentsContract.Root
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 35], application = Application::class)
class ContainerDocumentsProviderTest {
    @Test fun rootUsesAppName() {
        val app = RuntimeEnvironment.getApplication()
        app.filesDir.resolve("ubuntu").mkdirs()
        val provider = Robolectric.setupContentProvider(ContainerDocumentsProvider::class.java)
        provider.queryRoots(null).use { roots ->
            assertTrue(roots.moveToFirst())
            val title = roots.getString(roots.getColumnIndexOrThrow(Root.COLUMN_TITLE))
            assertEquals(app.applicationInfo.loadLabel(app.packageManager).toString(), title)
        }
    }
}
