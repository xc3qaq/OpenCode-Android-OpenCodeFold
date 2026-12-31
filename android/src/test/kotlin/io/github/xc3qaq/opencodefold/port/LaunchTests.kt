package io.github.xc3qaq.opencodefold.port

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.descendants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowSettings

@Implements(android.os.Environment::class)
class GrantedStorage : ShadowEnvironment() {
    companion object {
        @JvmStatic @Implementation fun isExternalStorageManager() = true
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 35], application = Application::class, shadows = [GrantedStorage::class])
class LaunchTests {
    private val app = RuntimeEnvironment.getApplication()

    private fun animationScale(scale: Float) {
        android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, scale)
    }

    @After fun reset() {
        LocalServer.awaitingConfirmation = emptyList()
        LocalServer.progress = null
        LocalServer.updating = false
        LocalServer.listener = null
        animationScale(1f)
    }

    private fun installed(current: Boolean = true) {
        app.installRuntime()
        if (!current) app.getSharedPreferences("runtime-hashes", 0).edit().putString("cli.tgz", "previous").commit()
        ShadowSettings.setCanDrawOverlays(true)
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(app.getSystemService(PowerManager::class.java)).setIgnoringBatteryOptimizations(app.packageName, true)
    }

    private val Launch.views get() = findViewById<ViewGroup>(android.R.id.content).descendants

    @Test fun notificationReturnsToLaunchWhileTheRuntimeIsUpdating() {
        installed(current = false)
        LocalServer.progress = 20 to "下载 OpenCode"
        for (mode in listOf(UiMode.MODE_DESKTOP, UiMode.MODE_MOBILE)) {
            UiMode.setMode(app, mode)
            UiMode.mainPendingIntent(app, 0).send()
            val intent = shadowOf(app).nextStartedActivity
            assertEquals(Launch::class.java.name, intent.component?.className)
            assertEquals(UiMode.ACTION_OPEN_MAIN, intent.action)
            val controller = Robolectric.buildActivity(Launch::class.java, intent).create().start().resume()
            assertTrue(controller.get().views.any { it is TextView && it.text == "20%" })
            assertFalse(controller.get().isFinishing)
            controller.pause().stop().destroy()
        }
    }

    @Test fun requiredUpdateWaitsForConfirmationAndHasNoSkip() {
        installed(current = false)
        LocalServer.awaitingConfirmation = listOf("cli.tgz")
        val launch = Robolectric.buildActivity(Launch::class.java).setup().get()
        assertTrue(launch.views.any { it is TextView && it.text == "需要更新运行环境" })
        assertFalse(launch.views.any { it is TextView && it.text == "暂不更新" })
        assertEquals(null, shadowOf(app).nextStartedService)
        launch.views.filterIsInstance<TextView>().single { it.text == "国内加速" }.performClick()
        launch.views.filterIsInstance<TextView>().single { it.text == "立即更新" }.performClick()
        assertTrue(RuntimeInstall(app).mirror)
        assertEquals(LocalServer::class.java.name, shadowOf(app).nextStartedService.component?.className)
        assertTrue(LocalServer.awaitingConfirmation.isEmpty())
        assertTrue(launch.views.any { it is TextView && it.text == "正在更新运行环境" })
        assertFalse(launch.isFinishing)
    }

    @Test fun backFromConfirmationDoesNotEnterMain() {
        installed(current = false)
        val launch = Robolectric.buildActivity(Launch::class.java).setup().get()
        LocalServer.awaitingConfirmation = listOf("cli.tgz")
        LocalServer.listener?.invoke(0, "")
        launch.onBackPressedDispatcher.onBackPressed()
        assertTrue(launch.isFinishing)
        assertEquals(null, shadowOf(app).nextStartedActivity)
        assertTrue(LocalServer.awaitingConfirmation.isNotEmpty())
    }

    @Test fun outdatedRuntimeShowsProgressUntilServiceIsReady() {
        installed(current = false)
        UiMode.setMode(app, UiMode.MODE_MOBILE)
        val launch = Robolectric.buildActivity(Launch::class.java).create().start().resume().get()
        assertEquals(LocalServer::class.java.name, shadowOf(app).nextStartedService.component?.className)
        LocalServer.updating = true
        LocalServer.listener?.invoke(0, "正在准备更新文件")
        assertFalse(launch.views.any { it is StartupSplashOverlay })
        assertTrue(launch.views.any { it is TextView && it.text == "正在更新运行环境" })
        assertTrue(launch.views.any { it is TextView && it.text == "查看日志" })
        assertFalse(launch.views.any { it.contentDescription?.startsWith("长按桌面") == true })
        LocalServer.listener?.invoke(32, "下载 OpenCode · 进度")
        assertTrue(launch.views.any { it is TextView && it.text == "32%" })
        LocalServer.listener?.invoke(96, "正在启动本地服务")
        assertFalse(launch.isFinishing)
        installed()
        LocalServer.listener?.invoke(100, "已就绪")
        assertTrue(launch.isFinishing)
        assertEquals(UiMode.ACTION_CONNECT_LOCAL, shadowOf(app).nextStartedActivity.action)
    }

    @Test fun settingsRestoresUpdateAndAllowsRetryWithAnotherSource() {
        installed(current = false)
        UiMode.setMode(app, UiMode.MODE_DESKTOP)
        LocalServer.progress = 42 to "下载 OpenCode"
        val intent = Intent(app, Launch::class.java).setAction(UiMode.ACTION_OPEN_MAIN)
        val launch = Robolectric.buildActivity(Launch::class.java, intent).create(Bundle()).start().resume().get()
        assertTrue(launch.views.any { it is TextView && it.text == "42%" })
        LocalServer.progress = -1 to "下载失败"
        LocalServer.listener?.invoke(-1, "下载失败")
        assertFalse(launch.isFinishing)
        assertTrue(launch.views.any { it is TextView && it.text == "更新失败" })
        launch.views.filterIsInstance<TextView>().single { it.text == "国内加速" }.performClick()
        launch.views.filterIsInstance<TextView>().single { it.text == "重试" }.performClick()
        assertTrue(RuntimeInstall(app).mirror)
        assertEquals(LocalServer::class.java.name, shadowOf(app).nextStartedService.component?.className)
    }

    @Test fun backgroundHashCheckCanSwitchSplashToLocalUpdate() {
        installed()
        val launch = Robolectric.buildActivity(Launch::class.java).create().start().resume().get()
        assertTrue(launch.views.any { it is StartupSplashOverlay })
        LocalServer.updating = true
        LocalServer.listener?.invoke(92, "正在解压桌面引擎")
        assertFalse(launch.views.any { it is StartupSplashOverlay })
        assertTrue(launch.views.any { it is TextView && it.text == "正在更新运行环境" })
        assertTrue(launch.views.any { it is TextView && it.text == "92%" })
        assertFalse(launch.isFinishing)
    }

    @Test fun restoredBootKeepsSplash() {
        installed()
        LocalServer.progress = 0 to "检查运行环境"
        val launch = Robolectric.buildActivity(Launch::class.java).create(Bundle()).get()
        assertTrue(launch.views.any { it is StartupSplashOverlay })
        assertFalse(launch.views.any { it is TextView && it.text == "检查运行环境" })
    }

    @Test fun settingsWithReadyServiceOpensSelectedInterface() {
        installed()
        UiMode.setMode(app, UiMode.MODE_DESKTOP)
        LocalServer.progress = 100 to "已就绪"
        val intent = Intent(app, Launch::class.java).setAction(UiMode.ACTION_OPEN_MAIN)
        val launch = Robolectric.buildActivity(Launch::class.java, intent).create().start().resume().get()
        assertTrue(launch.isFinishing)
    }

    @Test fun previousFailureDoesNotCancelNewBoot() {
        installed()
        LocalServer.progress = -1 to "启动失败"
        val launch = Robolectric.buildActivity(Launch::class.java).create().start().resume().get()
        assertTrue(launch.views.any { it is StartupSplashOverlay })
        LocalServer.listener?.invoke(-1, "服务不可用")
        assertTrue(launch.views.any { it is TextView && it.text == "重试" })
    }

    @Test fun backFromPermissionsReturnsToWelcome() {
        val state = Bundle().apply { putBoolean("permissions", true) }
        val launch = Robolectric.buildActivity(Launch::class.java).create(state).start().resume().get()
        assertTrue(launch.views.any { it is TextView && it.text == "开启所需权限" })
        launch.onBackPressedDispatcher.onBackPressed()
        assertFalse(launch.isFinishing)
        assertTrue(launch.views.any { it is TextView && it.text == "开始使用" })
    }

    @Test fun installProgressSurvivesRecreation() {
        LocalServer.progress = 32 to "正在下载"
        val launch = Robolectric.buildActivity(Launch::class.java).create(Bundle()).start().resume().get()
        assertTrue(launch.views.any { it is TextView && it.text == "32%" })
        assertTrue(launch.views.any { it is TextView && it.text == "正在安装运行环境" })
        assertTrue(launch.views.any { it.contentDescription?.startsWith("长按桌面") == true })
    }

    @Test fun serviceFinishingWhilePausedOpensOnceOnResume() {
        installed()
        UiMode.setMode(app, UiMode.MODE_MOBILE)
        animationScale(0f)
        LocalServer.progress = 96 to "正在启动本地服务"
        val controller = Robolectric.buildActivity(Launch::class.java).create().start().resume()
        controller.pause()
        LocalServer.progress = 100 to "已就绪"
        assertFalse(controller.get().isFinishing)
        controller.resume()
        assertTrue(controller.get().isFinishing)
        org.junit.Assert.assertEquals(UiMode.ACTION_CONNECT_LOCAL, shadowOf(app).nextStartedActivity.action)
    }

    @Test fun disabledAnimationsRevealWelcome() {
        animationScale(0f)
        val launch = Robolectric.buildActivity(Launch::class.java).create().get()
        assertFalse(launch.views.any { it is StartupSplashOverlay })
    }
}
