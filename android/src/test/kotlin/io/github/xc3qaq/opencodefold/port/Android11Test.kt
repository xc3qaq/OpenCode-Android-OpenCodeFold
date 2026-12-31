package io.github.xc3qaq.opencodefold.port

import ai.opencode.app.OpenCodeApplication
import ai.opencode.core.haptics.Haptic
import ai.opencode.core.haptics.HapticsClient
import ai.opencode.core.ui.DynamicSystemTheme
import ai.opencode.feature.settings.AppLanguageClient
import ai.opencode.feature.settings.AppVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = OpenCodeApplication::class)
class Android11Test {
    @Test fun mobileStartsWithSystemLanguageAndStaticColors() {
        val app = RuntimeEnvironment.getApplication()
        assertEquals(30, app.applicationInfo.minSdkVersion)
        assertNotEquals("?", AppVersion.current.version)
        assertNull(AppLanguageClient.liveValue.current())
        assertNotEquals(DynamicSystemTheme.colorScheme(app, true).background, DynamicSystemTheme.colorScheme(app, false).background)
        HapticsClient.liveValue.play(Haptic.tap)
    }
}
