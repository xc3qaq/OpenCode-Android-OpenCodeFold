package io.github.xc3qaq.opencodefold.port

import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MobileLaunchTest {
    @Test fun onlyStartupPassesTheWordmarkToMobile() {
        val context = RuntimeEnvironment.getApplication()
        UiMode.setMode(context, UiMode.MODE_MOBILE)
        assertEquals(true, UiMode.mobileIntent(context, fromSplash = true).getBooleanExtra("fromSplash", false))
        assertEquals(false, UiMode.mainIntent(context).getBooleanExtra("fromSplash", false))
    }

    @Test fun mobileOpensInLauncherTask() {
        val context = RuntimeEnvironment.getApplication()
        val intent = UiMode.mobileIntent(context)
        val activity = context.packageManager.getActivityInfo(requireNotNull(intent.component), 0)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TOP, activity.launchMode)
        assertEquals(0, intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
