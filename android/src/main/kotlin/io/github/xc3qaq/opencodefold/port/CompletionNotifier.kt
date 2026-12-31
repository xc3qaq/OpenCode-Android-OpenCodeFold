package io.github.xc3qaq.opencodefold.port

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.util.Base64
import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.Collections
import java.util.LinkedHashMap
import kotlin.concurrent.thread
import org.json.JSONObject

// 订阅本地 OpenCode SSE，任务完成后在应用不在前台时发系统通知
class CompletionNotifier(private val context: Context) {
    companion object {
        private const val TAG = "CompletionNotify"
        private const val CHANNEL_ID = "task"
        private val resumedActivities: MutableSet<android.app.Activity> =
            Collections.synchronizedSet(mutableSetOf())
        @Volatile private var attached = false

        @Synchronized
        fun attach(context: Context) {
            if (attached) return
            attached = true
            (context.applicationContext as Application).registerActivityLifecycleCallbacks(
                object : Application.ActivityLifecycleCallbacks {
                    override fun onActivityResumed(activity: android.app.Activity) { resumedActivities.add(activity) }
                    override fun onActivityPaused(activity: android.app.Activity) { resumedActivities.remove(activity) }
                    override fun onActivityCreated(activity: android.app.Activity, savedInstanceState: android.os.Bundle?) {}
                    override fun onActivityStarted(activity: android.app.Activity) {}
                    override fun onActivityStopped(activity: android.app.Activity) {}
                    override fun onActivitySaveInstanceState(activity: android.app.Activity, outState: android.os.Bundle) {}
                    override fun onActivityDestroyed(activity: android.app.Activity) {}
                })
        }
    }

    @Volatile private var active = false
    @Volatile private var connection: HttpURLConnection? = null
    private var serverUrl = ""
    private var auth = ""
    private val startedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val seen = Collections.synchronizedSet(
        Collections.newSetFromMap(object : LinkedHashMap<String, Boolean>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?) = size > 300
        })
    )

    fun start(url: String, password: String) {
        stop()
        active = true
        serverUrl = url
        auth = "Basic " + Base64.encodeToString("opencode:$password".toByteArray(), Base64.NO_WRAP)
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL_ID, "任务通知", NotificationManager.IMPORTANCE_DEFAULT))
        thread(name = "completion-sse", isDaemon = true) {
            while (active) {
                var conn: HttpURLConnection? = null
                try {
                    conn = URL("$url/api/event").openConnection() as HttpURLConnection
                    conn.instanceFollowRedirects = false
                    conn.connectTimeout = 5000
                    conn.readTimeout = 90000
                    conn.setRequestProperty("Authorization", auth)
                    conn.setRequestProperty("Accept", "text/event-stream")
                    connection = conn
                    val reader = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8))
                    val data = StringBuilder()
                    while (active) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) {
                            if (data.isNotEmpty()) {
                                val payload = data.toString()
                                data.setLength(0)
                                dispatch(payload)
                            }
                        } else if (line.startsWith("data:")) {
                            if (data.isNotEmpty()) data.append('\n')
                            data.append(line.substring(5).removePrefix(" "))
                        }
                    }
                } catch (e: SocketTimeoutException) {
                    Log.d(TAG, "SSE 空闲超时，重连")
                } catch (e: Exception) {
                    if (active) Log.w(TAG, "SSE 断开，2s 后重连: ${e.message}")
                } finally {
                    connection = null
                    runCatching { conn?.disconnect() }
                }
                if (active) runCatching { Thread.sleep(2000) }
            }
        }
    }

    fun stop() {
        active = false
        runCatching { connection?.disconnect() }
        connection = null
    }

    private fun dispatch(payload: String) {
        val event = runCatching { JSONObject(payload) }.getOrNull() ?: return
        val type = event.optString("type")
        if (type == "session.execution.started") {
            event.optJSONObject("data")?.optString("sessionID")?.let {
                if (it.isNotEmpty()) startedAt[it] = event.optLong("created", System.currentTimeMillis())
            }
            return
        }
        if (type != "session.execution.succeeded") return
        val id = event.optString("id")
        if (id.isNotEmpty() && !seen.add(id)) return
        val sessionID = event.optJSONObject("data")?.optString("sessionID").orEmpty()
        val cost = startedAt.remove(sessionID)?.let { durationText(System.currentTimeMillis() - it) }
        if (!canNotify()) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val text = sessionTitle(sessionID) ?: "「会话」已完成"
        if (!canNotify()) return
        val title = if (cost != null) "任务完成 · $cost" else "任务完成"
        val pi = UiMode.mainPendingIntent(context, sessionID.hashCode())
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(NotifyStyle.icon(context))
            .setColor(NotifyStyle.ACCENT)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle()
                .setBigContentTitle(title)
                .bigText("$text\n点按返回查看完整对话"))
            .setCategory(Notification.CATEGORY_STATUS)
            .setGroup("task_complete")
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
            .build()
        runCatching { manager.notify(sessionID.hashCode(), notification) }
            .onSuccess { Log.i(TAG, "已发送任务完成通知 session=$sessionID") }
            .onFailure { Log.w(TAG, "发送任务完成通知失败", it) }
    }

    private fun durationText(ms: Long): String {
        val sec = ms.coerceAtLeast(0) / 1000
        return when {
            sec < 1 -> "用时 <1 秒"
            sec < 60 -> "用时 ${sec} 秒"
            else -> "用时 ${sec / 60} 分 ${sec % 60} 秒"
        }
    }

    private fun canNotify(): Boolean {
        val interactive = context.getSystemService(PowerManager::class.java)?.isInteractive != false
        return active && (resumedActivities.isEmpty() || !interactive)
    }

    private fun sessionTitle(sessionID: String): String? {
        if (sessionID.isEmpty()) return null
        val http = runCatching { URL("$serverUrl/api/session/$sessionID").openConnection() as HttpURLConnection }.getOrNull() ?: return null
        return try {
            http.connectTimeout = 3000
            http.readTimeout = 3000
            http.setRequestProperty("Authorization", auth)
            if (http.responseCode != 200) return null
            val obj = JSONObject(http.inputStream.bufferedReader().use { it.readText() })
            val item = obj.optJSONObject("data") ?: obj
            item.optString("title").takeIf { it.isNotBlank() && it != "New session" }?.let { "「$it」已完成" }
        } catch (_: Exception) {
            null
        } finally {
            http.disconnect()
        }
    }
}
