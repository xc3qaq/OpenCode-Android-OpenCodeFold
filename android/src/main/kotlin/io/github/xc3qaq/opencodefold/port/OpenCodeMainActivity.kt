package io.github.xc3qaq.opencodefold.port

import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.system.Os
import android.view.View
import android.view.ViewGroup
import dev.rune.RuneActivity

class OpenCodeMainActivity : RuneActivity() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var landingOverlay: StartupSplashOverlay? = null
    private var fadeStarted = false

    override fun createSplashView(): View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        if (UiMode.mode(this) == UiMode.MODE_MOBILE) {
            startActivity(Intent(this, Launch::class.java))
            finish()
            return
        }
        window.setBackgroundDrawable(ColorDrawable(0xff161616.toInt()))
        if (Os.getenv("OPENCODE_SERVER_URL") == null) {
            startForegroundService(Intent(this, LocalServer::class.java))
            startActivity(Intent(this, Launch::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            finish()
            return
        }
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent.hasExtra("desktopZoom")) attachLandingOverlay()
    }



    private fun attachLandingOverlay() {
        val overlay = StartupSplashOverlay(this, initialProgress = 1f)
        overlay.desktop = DesktopLayout(intent.getBooleanExtra("bottomNavigation", false), intent.getFloatExtra("desktopZoom", 1f))
        landingOverlay = overlay
        (findViewById(android.R.id.content) as ViewGroup).addView(overlay, ViewGroup.LayoutParams(-1, -1))
        if (runeView.hasPresentedFirstFrame) {
            beginLandingFade()
        } else {
            runeView.onFirstFrame = { beginLandingFade() }
            mainHandler.postDelayed({ beginLandingFade() }, 450L)
        }
    }

    private fun beginLandingFade() {
        val overlay = landingOverlay ?: return
        if (fadeStarted || isFinishing) return
        fadeStarted = true
        mainHandler.removeCallbacksAndMessages(null)
        overlay.fadeOut { removeLandingOverlay() }
    }

    private fun removeLandingOverlay() {
        val overlay = landingOverlay ?: return
        landingOverlay = null
        overlay.cleanup()
        (overlay.parent as? ViewGroup)?.removeView(overlay)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        removeLandingOverlay()
        super.onDestroy()
    }
}
