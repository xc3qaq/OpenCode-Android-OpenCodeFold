package io.github.xc3qaq.opencodefold.port

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import android.graphics.Rect
import android.view.View.MeasureSpec
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "mdpi")
class WordmarkTests {
    private val app = RuntimeEnvironment.getApplication()

    private fun bottomNavigation() {
        val file = app.filesDir.resolve("data/rune-opencode.debug/opencode.sqlite")
        file.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use {
            it.execSQL("CREATE TABLE state (name TEXT, key TEXT, value TEXT)")
            it.execSQL("""INSERT INTO state VALUES ('opencode.global.dat','settings.v3','{"general":{"mobileTitlebarPosition":"bottom"}}')""")
        }
    }

    private fun bounds(width: Int, height: Int, bottom: Int = 0, right: Int = 0): Rect {
        val overlay = StartupSplashOverlay(app, 1f)
        overlay.desktop = DesktopLayout.read(app)
        overlay.setPadding(0, 40, right, bottom)
        overlay.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        overlay.layout(0, 0, width, height)
        return Rect().also { overlay.getChildAt(0).getHitRect(it) }
    }

    @Test fun topTitlebarWithSystemBars() {
        assertEquals(Rect(63, 271, 297, 313), bounds(360, 800))
        assertEquals(Rect(63, 259, 297, 301), bounds(360, 800, bottom = 48))
    }

    @Test fun bottomTitlebarMovesPanelToTop() {
        bottomNavigation()
        assertEquals(Rect(63, 223, 297, 265), bounds(360, 800))
        assertEquals(Rect(63, 211, 297, 253), bounds(360, 800, bottom = 48))
    }

    @Test fun wideWindowIgnoresMobileNavigationPreference() {
        val top = bounds(900, 800)
        bottomNavigation()
        assertEquals(top, bounds(900, 800))
    }

    @Test fun rotatedPhoneKeepsNarrowLayoutWithSideNavigation() {
        bottomNavigation()
        assertEquals(Rect(149, 113, 695, 211), bounds(892, 360, right = 48))
    }
}
