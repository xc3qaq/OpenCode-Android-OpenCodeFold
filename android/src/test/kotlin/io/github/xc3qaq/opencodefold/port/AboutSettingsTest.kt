package io.github.xc3qaq.opencodefold.port

import ai.opencode.app.BuildConfig
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.activity.BackEventCompat
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.core.view.descendants
import java.time.Duration
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 35], application = Application::class, qualifiers = "w390dp-h900dp-mdpi")
class AboutSettingsTest {
    private val controller = Robolectric.buildActivity(SettingsActivity::class.java)
    private val activity get() = controller.get()
    private val main get() = shadowOf(Looper.getMainLooper())
    private val root by lazy { (activity.window.decorView as ViewGroup).descendants.filterIsInstance<RootForTest>().first() }

    private fun frames(count: Int) = repeat(count) { main.idleFor(Duration.ofMillis(16)) }
    private fun nodes() = root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
    private fun row(text: String) = nodes().single { node ->
        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true
    }
    private fun logo() = nodes().single {
        it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("OpenCode Fold 标志") == true
    }
    private fun click(text: String) {
        assertTrue(row(text).config[SemanticsActions.OnClick].action!!.invoke())
    }

    @Before fun openAbout() {
        ShadowChoreographer.setPaused(true)
        controller.setup()
        frames(4)
        click("关于项目")
        frames(90)
    }

    @After fun close() {
        controller.pause().stop().destroy()
        frames(4)
    }

    private fun tap(x: Float = logo().boundsInRoot.center.x) {
        val time = SystemClock.uptimeMillis()
        val y = logo().boundsInRoot.center.y
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(time, time, action, x, y, 0)
            activity.dispatchTouchEvent(event)
            event.recycle()
        }
    }

    @Test @Config(sdk = [35]) @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun dotsRippleWithTheWordmarkAndWithTouchesDuringPlayback() {
        val decor = activity.window.decorView
        val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        val bounds = logo().boundsInRoot
        fun greenDots(left: Float, right: Float): Int {
            decor.draw(Canvas(bitmap))
            var count = 0
            for (x in left.toInt() until right.toInt()) for (y in bounds.top.toInt() until bounds.bottom.toInt()) {
                val pixel = bitmap.getPixel(x, y)
                if (Color.green(pixel) - Color.red(pixel) > 25) count++
            }
            return count
        }
        fun left() = greenDots(bounds.left, bounds.left + 44)
        fun right() = greenDots(bounds.right - 44, bounds.right)
        assertEquals(0, left() + right())
        assertTrue(logo().config[SemanticsActions.OnClick].action!!.invoke())
        frames(13)
        assertTrue(left() + right() > 0)
        frames(18)
        tap(bounds.left + 22)
        frames(4)
        assertTrue(left() > right())
        tap(bounds.right - 22)
        frames(4)
        assertTrue(right() > left())
        frames(42)
        assertEquals(0, left() + right())
        Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        frames(4)
        tap(bounds.left + 22)
        frames(4)
        assertEquals(0, left() + right())
    }

    @Test fun rapidTapsPlayOnceAndAllowImmediateReplay() {
        repeat(3) {
            tap()
            frames(8)
            assertNull(logo().config.getOrNull(SemanticsActions.OnClick))
        }
        frames(48)
        assertNotNull(logo().config.getOrNull(SemanticsActions.OnClick))
        tap()
        frames(2)
        assertNull(logo().config.getOrNull(SemanticsActions.OnClick))
    }

    @Test fun backButtonReturnsDuringPlayback() {
        assertTrue(logo().config[SemanticsActions.OnClick].action!!.invoke())
        frames(6)
        val back = nodes().single {
            it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("Back") == true
        }
        assertTrue(back.config[SemanticsActions.OnClick].action!!.invoke())
        frames(16)
        row("设备权限")
        assertFalse(nodes().any {
            it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("OpenCode Fold 标志") == true
        })
        assertFalse(activity.isFinishing)
    }

    @Test @Config(sdk = [35]) fun predictiveBackCanCancelThenCommit() {
        val back = activity.onBackPressedDispatcher
        fun swipe() {
            back.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
            frames(2)
            back.dispatchOnBackProgressed(BackEventCompat(120f, 300f, .55f, BackEventCompat.EDGE_LEFT))
            frames(4)
        }
        val width = logo().boundsInRoot.width
        assertTrue(logo().config[SemanticsActions.OnClick].action!!.invoke())
        frames(6)
        swipe()
        assertTrue(logo().boundsInRoot.width < width)
        back.dispatchOnBackCancelled()
        frames(48)
        assertEquals(width, logo().boundsInRoot.width, .5f)
        assertTrue(logo().config[SemanticsActions.OnClick].action!!.invoke())
        swipe()
        back.onBackPressed()
        frames(28)
        row("设备权限")
        assertFalse(activity.isFinishing)
    }

    @Test fun aboutShowsEntryToCategorizedCreditsAndOpensLinks() {
        row("OpenCode Fold")
        row("v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        row("项目鸣谢")
        assertFalse(nodes().any {
            it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == "OpenCode Mobile" } == true
        })
        assertTrue(logo().config[SemanticsActions.OnClick].action!!.invoke())
        Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        frames(30)
        assertNull(logo().config.getOrNull(SemanticsActions.OnClick))
        val repo = "https://github.com/xc3qaq/OpenCode-Android-OpenCodeFold"
        for ((title, url) in listOf(
            "检查更新" to "$repo/releases",
            "项目主页" to repo,
        )) {
            click(title)
            val intent = shadowOf(activity).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals(url, intent.dataString)
        }

        click("项目鸣谢")
        frames(30)
        val scroller = nodes().first { SemanticsActions.ScrollBy in it.config }
        fun scrollTo(text: String) {
            repeat(10) {
                if (nodes().any { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true }) return
                scroller.config[SemanticsActions.ScrollBy].action!!.invoke(0f, 400f)
                frames(4)
            }
            row(text)
        }
        fun verifyLink(title: String, url: String) {
            scrollTo(title)
            click(title)
            val intent = shadowOf(activity).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals(url, intent.dataString)
        }
        scrollTo("核心上游")
        verifyLink("OpenCode", "https://github.com/anomalyco/opencode")
        verifyLink("OpenCode Mobile", "https://github.com/anomalyco/opencode-mobile")
        verifyLink("Rune", "https://github.com/anomalyco/rune")
        verifyLink("PsychoScript", "https://github.com/anomalyco/psychoscript")
        scrollTo("容器与系统桥接")
        verifyLink("tawcroot", "https://github.com/wmww/tawc")
        verifyLink("Shizuku", "https://github.com/RikkaApps/Shizuku-API")
        scrollTo("压缩与字体")
        verifyLink("Zstandard & zstd-jni", "https://github.com/facebook/zstd")
        verifyLink("IBM Plex Mono", "https://github.com/IBM/plex")
        scrollTo("完整声明")
        verifyLink("全部开源鸣谢", "$repo/blob/HEAD/NOTICE.md")
        verifyLink("桌面端依赖清单", "$repo/blob/HEAD/licenses/desktop.md")

        activity.onBackPressedDispatcher.onBackPressed()
        frames(30)
        row("项目鸣谢")
        assertFalse(activity.isFinishing)

        activity.onBackPressedDispatcher.onBackPressed()
        frames(30)
        row("设备权限")
        assertFalse(activity.isFinishing)
    }
}
