package io.github.xc3qaq.opencodefold.port

import androidx.annotation.VisibleForTesting
import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.system.Os
import android.util.Base64
import android.util.Log
import android.view.View
import android.view.WindowManager
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread
import org.json.JSONObject

class LocalServer : Service() {
    private val root by lazy { File(filesDir, "ubuntu") }
    @Volatile private var bridge: DeviceBridge? = null
    @Volatile private var process: Process? = null
    @Volatile private var reinstallStarted = false
    private var wakeLock: PowerManager.WakeLock? = null
    private val overlayHandler = Handler(Looper.getMainLooper())
    private var overlayView: View? = null
    private val notifier by lazy { CompletionNotifier(applicationContext) }
    private val overlayTick = object : Runnable {
        override fun run() {
            syncOverlay()
            overlayHandler.postDelayed(this, 3000)
        }
    }

    // 1×1 全透明且不拦截触摸的悬浮窗，防止退到后台被系统冻结
    private fun syncOverlay() {
        val wm = applicationContext.getSystemService(WindowManager::class.java) ?: return
        if (!Settings.canDrawOverlays(this)) {
            overlayView?.let { runCatching { wm.removeView(it) } }
            overlayView = null
            return
        }
        if (overlayView != null) return
        val view = View(this).apply { setBackgroundColor(Color.TRANSPARENT) }
        val params = WindowManager.LayoutParams(
            1, 1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        try {
            wm.addView(view, params)
            overlayView = view
            Log.i("OpenCodePort", "后台保活悬浮窗已挂载")
        } catch (e: Exception) {
            Log.w("OpenCodePort", "挂载保活悬浮窗失败", e)
        }
    }

    private fun removeOverlay() {
        overlayHandler.removeCallbacks(overlayTick)
        overlayView?.let { runCatching { applicationContext.getSystemService(WindowManager::class.java)?.removeView(it) } }
        overlayView = null
    }

    companion object {
        const val ACTION_REINSTALL = "io.github.xc3qaq.opencodefold.action.REINSTALL"
        var progress: Pair<Int, String>? = null
            @VisibleForTesting internal set
        internal var awaitingConfirmation = emptyList<String>()
        var updating = false
            @VisibleForTesting internal set
        @Volatile var reinstalling = false
            private set
        var listener: ((Int, String) -> Unit)? = null
        val monitor = SlowDownloadMonitor(clockMs = { android.os.SystemClock.elapsedRealtime() })
        @Volatile private var activeHttp: HttpURLConnection? = null
        @Volatile private var epoch = 0

        fun switchToMirror() {
            monitor.dismiss()
            epoch++
            activeHttp?.disconnect()
        }

        fun continueWithoutSwitch() {
            monitor.dismiss()
        }

        fun requestStart(context: Context) {
            if ((progress?.first ?: -1) >= 0) return
            progress = null
            context.startForegroundService(Intent(context, LocalServer::class.java))
        }

        fun requestReinstall(context: Context) {
            if (reinstalling) return
            awaitingConfirmation = emptyList()
            reinstalling = true
            progress = 0 to "正在停止本地服务"
            context.startForegroundService(Intent(context, LocalServer::class.java).setAction(ACTION_REINSTALL))
        }
    }

    private fun report(percent: Int, text: String, update: Boolean = false) {
        mainExecutor.execute {
            if (percent >= 0) updating = update
            progress = percent to text
            listener?.invoke(percent, text)
        }
    }

    override fun onBind(intent: Intent?) = null
    override fun onCreate() {
        super.onCreate()
        CompletionNotifier.attach(this)
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("local","本地服务",NotificationManager.IMPORTANCE_LOW))
        manager.deleteNotificationChannel("rune.notifications.default")
        manager.deleteNotificationChannel("rune.notifications.urgent")
        val openApp = UiMode.mainPendingIntent(this, 0)
        startForeground(1, Notification.Builder(this,"local")
            .setSmallIcon(NotifyStyle.icon(this))
            .setColor(NotifyStyle.ACCENT)
            .setContentTitle("OpenCode Fold")
            .setContentText("本地服务运行中 · 点按返回")
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp)
            .build())
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "foldcode:server").apply {
            setReferenceCounted(false)
            acquire()
        }
        overlayHandler.post(overlayTick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        if (intent?.action == ACTION_REINSTALL) {
            if (!reinstallStarted) {
                reinstallStarted = true
                reinstalling = true
                progress = 2 to "正在清理旧环境"
                thread(name = "reinstall-runtime") { runReinstall() }
            }
            progress?.let { p -> mainExecutor.execute { listener?.invoke(p.first, p.second) } }
            return START_STICKY
        }
        if (reinstalling) return START_STICKY
        if (intent == null && !RuntimeInstall(this).installed) return START_STICKY
        if ((progress?.first ?: -1) >= 0) {
            progress?.let { listener?.invoke(it.first, it.second) }
            return START_STICKY
        }
        if (process?.isAlive == true) return START_STICKY
        updating = false
        progress = 0 to "正在准备运行环境"
        epoch++
        thread { installAndBoot() }
        return START_STICKY
    }

    private fun installAndBoot() {
        var runEpoch = epoch
        val update = root.isDirectory
        fun installing(n: Int, text: String) = report(n, text, update)
        try {
            while (true) {
                runEpoch = epoch
                try {
                    val pending = RuntimeInstall(this).install(::installing, monitor,
                        isCancelled = { runEpoch != epoch },
                        onConnection = { activeHttp = it })
                    if (runEpoch != epoch) continue
                    if (pending.isNotEmpty()) {
                        mainExecutor.execute {
                            if (runEpoch != epoch) return@execute
                            awaitingConfirmation = pending
                            progress = null
                            listener?.invoke(0, "")
                            stopSelf()
                        }
                        return
                    }
                    break
                } catch (e: CancellationException) {
                    if (runEpoch != epoch) continue else throw e
                }
            }
            if (runEpoch != epoch) return
            monitor.endDownload()
            DesktopEngine.prepare(this) { installing(92, "正在解压桌面引擎") }
            report(96, "正在启动本地服务")
            boot()
            if (runEpoch != epoch) return
            reinstalling = false
            report(100, "已就绪")
            val status = process?.waitFor() ?: return
            if (runEpoch != epoch) return
            error("本地服务已退出（$status），请重试")
        } catch (e: CancellationException) {
            if (runEpoch != epoch) return
            reinstalling = false
            Log.i("OpenCodePort", "Install cancelled")
        } catch (e: Exception) {
            if (runEpoch != epoch) return
            reinstalling = false
            notifier.stop()
            bridge?.close()
            process?.destroy()
            process = null
            Log.e("OpenCodePort", "启动失败", e)
            monitor.endDownload()
            report(-1, e.message ?: "启动失败，请重试")
        }
    }

    private fun runReinstall() {
        try {
            report(1, "正在停止本地服务")
            notifier.stop()
            monitor.dismiss()
            monitor.endDownload()
            epoch++
            activeHttp?.disconnect()
            bridge?.close()
            stopProcessTree()
            check(!hasMountsUnder(root.path)) { "容器挂载点尚未卸载，已中止清理以保护存储" }
            report(3, "正在清除容器和用户文件")
            forceDelete(root)
            forceDelete(File(filesDir, "stage"))
            forceDelete(File(filesDir, "runtime-update"))
            forceDelete(File(filesDir, "runtime-download"))
            val docs = File(filesDir, "Documents")
            forceDelete(docs)
            docs.mkdirs()
            getSharedPreferences("runtime", MODE_PRIVATE).edit()
                .putBoolean("ui_mode_chosen", false)
                .commit()
            progress = 4 to "正在准备下载"
            File(filesDir, "port").delete()
            installAndBoot()
        } catch (e: Exception) {
            reinstalling = false
            reinstallStarted = false
            Log.e("OpenCodePort", "重装失败", e)
            monitor.endDownload()
            report(-1, e.message ?: "重装失败，请重试")
        }
    }

    private fun stopProcessTree() {
        val child = process
        process = null
        runCatching { child?.outputStream?.close() }
        runCatching { child?.destroy() }
        val seeds = mutableSetOf<Int>()
        File("/proc").listFiles()?.forEach { dir ->
            val pid = dir.name.toIntOrNull() ?: return@forEach
            if (pid == android.os.Process.myPid()) return@forEach
            runCatching {
                if (android.system.Os.stat(dir.path).st_uid != android.os.Process.myUid()) return@runCatching
                val cmd = File(dir, "cmdline").readBytes().toString(Charsets.UTF_8).replace('\u0000', ' ')
                if (cmd.contains("opencode serve") || cmd.contains("libtawcroot.so")) seeds.add(pid)
            }
        }
        val allPids = mutableSetOf<Int>()
        seeds.forEach { allPids.add(it); allPids.addAll(collectDescendants(it)) }
        allPids.sortedDescending().forEach { p ->
            if (p != android.os.Process.myPid()) runCatching { android.system.Os.kill(p, android.system.OsConstants.SIGKILL) }
        }
        runCatching { child?.waitFor(3, java.util.concurrent.TimeUnit.SECONDS) }
    }

    private fun collectDescendants(pid: Int): List<Int> {
        val result = mutableListOf<Int>()
        val children = runCatching { File("/proc/$pid/task/$pid/children").readText() }.getOrDefault("")
        children.split(Regex("\\s+")).mapNotNull { it.toIntOrNull() }.forEach { childPid ->
            result.add(childPid)
            result.addAll(collectDescendants(childPid))
        }
        return result
    }

    private fun mountsUnder(prefix: String): List<String> =
        File("/proc/self/mountinfo").readLines().mapNotNull { line ->
            val fields = line.split(" ")
            if (fields.size > 5) fields[4].replace("\\040", " ") else null
        }.filter { it == prefix || it.startsWith("$prefix/") }

    private fun hasMountsUnder(prefix: String): Boolean =
        runCatching { mountsUnder(prefix).isNotEmpty() }.getOrDefault(false)

    private fun forceDelete(target: File) {
        val path = target.toPath()
        if (!java.nio.file.Files.exists(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return
        java.nio.file.Files.walk(path).use { stream ->
            val all = stream.sorted(Comparator.reverseOrder()).collect(java.util.stream.Collectors.toList())
            for (p in all) {
                runCatching {
                    if (java.nio.file.Files.isDirectory(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                        p.toFile().setWritable(true, true)
                        p.toFile().setExecutable(true, true)
                    }
                    java.nio.file.Files.deleteIfExists(p)
                }
            }
        }
    }

    private fun boot() {
        val network = getSystemService(ConnectivityManager::class.java)
        val dns = network.getLinkProperties(network.activeNetwork)?.dnsServers.orEmpty()
        File(root,"etc/resolv.conf").writeText(dns.joinToString("") { "nameserver ${it.hostAddress}\n" })
        val prefs = getSharedPreferences("runtime", MODE_PRIVATE)
        val password = prefs.getString("server_password", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("server_password", it).apply()
        }
        val launcher = File(applicationInfo.nativeLibraryDir,"libtawcroot.so")
        val log = File(cacheDir,"server.log")
        val docs = File(filesDir, "Documents")
        docs.mkdirs()
        File(root, docs.path.removePrefix("/")).mkdirs()
        val portFile = File(filesDir, "port")
        val port = if (portFile.exists()) portFile.readText().toIntOrNull() ?: 0 else 0
        val cmd = "set -e; cd /workspace; exec opencode serve --stdio --port $port"
        val args = mutableListOf(launcher.path,"-s","-r",root.path,"-b","/dev:/dev",
            "-b","/proc:/proc","-b","/sys:/sys","-b","${docs.path}:${docs.path}")
        File(root, "sdcard").mkdirs()
        args.addAll(listOf("-b","/storage/emulated/0:/sdcard"))
        args.addAll(listOf("--","/usr/bin/env","HOME=/root","LANG=C.UTF-8",
            "PATH=/usr/local/bin:/usr/bin:/bin","TMPDIR=/tmp","/bin/bash","-c",cmd))
        val device = DeviceBridge(applicationContext)
        bridge = device
        device.start(applicationContext, root)
        val child = ProcessBuilder(args)
            .directory(root).redirectError(log).apply {
                environment().clear()
                environment()["TMPDIR"] = cacheDir.path
                environment()["FOLDCODE_SOCKET"] = device.name
                environment()["OPENCODE_PASSWORD"] = password
            }.start()
        process = child
        val firstLine = CompletableFuture<String?>()
        thread(name = "opencode-stdout", isDaemon = true) {
            runCatching {
                child.inputStream.bufferedReader().use { stdout ->
                    firstLine.complete(stdout.readLine())
                    while (stdout.readLine() != null) Unit
                }
            }.onFailure { firstLine.completeExceptionally(it) }
        }
        val line = try {
            firstLine.get(60, TimeUnit.SECONDS) ?: error("OpenCode 启动失败，详见 server.log")
        } catch (_: TimeoutException) {
            error("本地服务启动超时，请重试")
        }
        val url = JSONObject(line).getString("url").trimEnd('/')
        check(URL(url).host == "127.0.0.1")
        portFile.writeText(URL(url).port.toString())
        val http = URL("$url/api/info").openConnection() as HttpURLConnection
        http.instanceFollowRedirects = false
        http.connectTimeout = 5000
        http.readTimeout = 10000
        http.setRequestProperty("Authorization","Basic " + Base64.encodeToString("opencode:$password".toByteArray(),Base64.NO_WRAP))
        check(http.responseCode == 200) { "OpenCode API ${http.responseCode}" }
        http.inputStream.close()
        http.disconnect()
        Os.setenv("HOME",filesDir.path,true)
        Os.setenv("TMPDIR",cacheDir.path,true)
        Os.setenv("OPENCODE_SERVER_URL",url,true)
        Os.setenv("OPENCODE_SERVER_PASSWORD",password,true)
        notifier.start(url, password)
        Log.i("OpenCodePort","Local API ready")
    }

    override fun onDestroy() {
        notifier.stop()
        bridge?.close()
        epoch++
        monitor.endDownload()
        activeHttp?.disconnect()
        updating = false
        progress = null
        runCatching { process?.outputStream?.close() }
        process?.destroy()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        removeOverlay()
        super.onDestroy()
    }
}
