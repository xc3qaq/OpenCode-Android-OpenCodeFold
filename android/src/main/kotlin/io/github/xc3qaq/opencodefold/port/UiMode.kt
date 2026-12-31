package io.github.xc3qaq.opencodefold.port

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.system.Os

object UiMode {
    const val MODE_DESKTOP = "desktop"
    const val MODE_MOBILE = "mobile"
    const val ACTION_CONNECT_LOCAL = "io.github.xc3qaq.opencodefold.action.CONNECT_LOCAL"
    const val ACTION_OPEN_MAIN = "io.github.xc3qaq.opencodefold.action.OPEN_MAIN"

    fun mode(context: Context): String =
        context.getSharedPreferences("runtime", Context.MODE_PRIVATE)
            .getString("ui_mode", MODE_DESKTOP) ?: MODE_DESKTOP

    fun isChosen(context: Context): Boolean =
        context.getSharedPreferences("runtime", Context.MODE_PRIVATE)
            .getBoolean("ui_mode_chosen", false)

    fun setMode(context: Context, mode: String) {
        context.getSharedPreferences("runtime", Context.MODE_PRIVATE).edit()
            .putString("ui_mode", if (mode == MODE_MOBILE) MODE_MOBILE else MODE_DESKTOP)
            .putBoolean("ui_mode_chosen", true)
            .apply()
    }

    fun mobileIntent(context: Context, fromSplash: Boolean = false): Intent =
        Intent(ACTION_CONNECT_LOCAL)
            .setClassName(context.packageName, "ai.opencode.app.MainActivity")
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .apply {
                if (fromSplash) putExtra("fromSplash", true)
                val port = java.io.File(context.filesDir, "port")
                    .takeIf { it.exists() }?.readText()?.trim()?.toIntOrNull()
                val url = Os.getenv("OPENCODE_SERVER_URL")
                    ?: port?.let { "http://127.0.0.1:$it" }
                val password = Os.getenv("OPENCODE_SERVER_PASSWORD")
                    ?: context.getSharedPreferences("runtime", Context.MODE_PRIVATE).getString("server_password", null)
                url?.let { putExtra("url", it) }
                password?.let { putExtra("password", it) }
            }

    fun mainIntent(context: Context): Intent = when {
        LocalServer.progress?.first != 100 -> Intent(context, Launch::class.java)
            .setAction(ACTION_OPEN_MAIN)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        mode(context) == MODE_MOBILE -> mobileIntent(context)
        else -> Intent(context, OpenCodeMainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun mainPendingIntent(context: Context, requestCode: Int): PendingIntent =
        PendingIntent.getActivity(context, requestCode, mainIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}
