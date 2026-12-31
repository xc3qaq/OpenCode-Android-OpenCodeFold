package io.github.xc3qaq.opencodefold.port

import android.app.Application
import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import rikka.shizuku.Shizuku

@Implements(Shizuku::class, isInAndroidSdk = false)
class FakeShizuku {
    companion object {
        val binds = AtomicInteger()
        val unbinds = AtomicInteger()
        val entered = CountDownLatch(2)
        val component = ComponentName("test", "test.Shell")
        lateinit var current: ServiceConnection

        @JvmStatic @Implementation fun pingBinder() = true
        @JvmStatic @Implementation fun getVersion() = 13
        @JvmStatic @Implementation fun checkSelfPermission() = PackageManager.PERMISSION_GRANTED
        @JvmStatic @Implementation fun getUid() = 0

        @JvmStatic @Implementation
        fun bindUserService(args: Shizuku.UserServiceArgs, connection: ServiceConnection) {
            binds.incrementAndGet()
            current = connection
            connection.onServiceConnected(component, object : IShizukuShell.Stub() {
                override fun execute(command: String, expectedUid: Int): String {
                    entered.countDown()
                    check(entered.await(2, TimeUnit.SECONDS)) { "calls did not overlap" }
                    return command
                }
                override fun destroy() {}
            })
        }

        @JvmStatic @Implementation
        fun unbindUserService(args: Shizuku.UserServiceArgs, connection: ServiceConnection, remove: Boolean) {
            unbinds.incrementAndGet()
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, shadows = [FakeShizuku::class], instrumentedPackages = ["rikka.shizuku"])
class ShizukuConcurrencyTest {
    @Test fun concurrentCommandsShareOneBindingAndRecoverAfterDisconnect() {
        val shell = DeviceShell(RuntimeEnvironment.getApplication())
        val tool = DeviceTool.SHIZUKU
        shell.set(tool, true)
        val results = (1..2).map { i -> CompletableFuture.supplyAsync { shell.execute(tool, "echo $i") } }
        assertEquals(listOf("echo 1", "echo 2"), results.map { it.get(5, TimeUnit.SECONDS) })
        assertEquals(1, FakeShizuku.binds.get())
        assertEquals(0, FakeShizuku.unbinds.get())
        val old = FakeShizuku.current
        old.onServiceDisconnected(FakeShizuku.component)
        assertEquals("echo 3", shell.execute(tool, "echo 3"))
        old.onServiceDisconnected(FakeShizuku.component)
        assertEquals("echo 4", shell.execute(tool, "echo 4"))
        assertEquals(2, FakeShizuku.binds.get())
        shell.set(tool, false)
        assertThrows(IllegalStateException::class.java) { shell.execute(tool, "echo 5") }
        shell.close()
        shell.close()
        assertEquals(1, FakeShizuku.unbinds.get())
    }
}
