package io.github.xc3qaq.opencodefold.port

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Process
import androidx.annotation.Keep
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread
import rikka.shizuku.Shizuku

internal enum class ToolAccess(val reason: String? = null) {
    Ready, Request, Checking("正在验证授权。"),
    NoService("请先安装并启动 Shizuku。"),
    NoSu("未找到可用的 su。若设备已 Root，请在权限管理器中授权 OpenCode Fold。"),
    Outdated("请更新 Shizuku。"),
    Denied("尚未获得授权，请在对应的权限管理器中允许 OpenCode Fold 后返回。"),
    Unknown("无法确认 Shizuku 的执行身份。");

    fun canToggle(checked: Boolean) = checked || this == Ready || this == Request
}

internal fun shizukuAccess(uid: Int) = when (uid) {
    0, 2000 -> ToolAccess.Ready
    else -> ToolAccess.Unknown
}

internal enum class DeviceTool(val title: String) {
    SHELL("设备 Shell"), SHIZUKU("Shizuku"), ROOT("Root 权限");

    fun checkAccess(enabled: Set<DeviceTool>, uid: Int = -1) {
        check(this in enabled) { "$title 已关闭" }
        if (this == SHIZUKU) {
            val access = shizukuAccess(uid)
            check(access == ToolAccess.Ready) { requireNotNull(access.reason) }
        }
    }
}

internal fun validateCommand(command: String) {
    require(command.isNotBlank() && command.length <= 32768 && '\u0000' !in command) { "命令无效或过长" }
}

internal fun runShell(builder: ProcessBuilder, timeoutMs: Long = 60000): String {
    builder.environment().keys.removeAll { it.startsWith("OPENCODE_") || it.startsWith("FOLDCODE_") }
    val process = builder.redirectErrorStream(true).start()
    val result = CompletableFuture<String>()
    try {
        process.outputStream.close()
        thread(isDaemon = true, name = "device-output") {
            try {
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var truncated = false
                process.inputStream.use { input ->
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        val keep = minOf(n, 65536 - output.size())
                        output.write(buffer, 0, keep)
                        if (keep < n) truncated = true
                    }
                }
                result.complete(output.toString("UTF-8") + if (truncated) "\n[输出已截断]" else "")
            } catch (e: Exception) {
                result.completeExceptionally(e)
            }
        }
        if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) throw TimeoutException("命令执行超时")
        return "exit: ${process.exitValue()}\n${result.get(2, TimeUnit.SECONDS)}"
    } finally {
        if (process.isAlive) process.destroyForcibly()
        process.inputStream.close()
    }
}

internal fun hasSu() = System.getenv("PATH").orEmpty().split(':').any { File(it, "su").canExecute() }

internal fun rootAvailable(): Boolean {
    val result = runShell(ProcessBuilder("su", "-c", "/system/bin/id -u"), 20000)
    return result.startsWith("exit: 0\n") && result.trimEnd().substringAfterLast('\n') == "0"
}

internal fun shizukuUid(): Int {
    check(Shizuku.pingBinder()) { "Shizuku 未运行" }
    check(Shizuku.getVersion() >= 11) { "请更新 Shizuku" }
    check(Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) { "Shizuku 未授权" }
    return Shizuku.getUid()
}

internal class DeviceShell(private val context: Context) : Closeable {
    private val prefs = context.getSharedPreferences("device_tools", Context.MODE_PRIVATE)
    private var binding: ShizukuBinding? = null
    private var closed = false

    fun enabled() = DeviceTool.entries.filterTo(mutableSetOf()) { prefs.getBoolean(it.name, false) }

    fun set(tool: DeviceTool, enabled: Boolean) {
        prefs.edit().putBoolean(tool.name, enabled).apply()
    }

    fun execute(tool: DeviceTool, command: String): String {
        validateCommand(command)
        val uid = if (tool == DeviceTool.SHIZUKU && tool in enabled()) shizukuUid() else -1
        tool.checkAccess(enabled(), uid)
        return when (tool) {
            DeviceTool.SHELL -> runShell(ProcessBuilder("/system/bin/sh", "-c", command))
            DeviceTool.ROOT -> {
                val quoted = command.replace("'", "'\\''")
                val script = """[ "$(/system/bin/id -u)" = 0 ] || { echo "未获得 Root 授权" >&2; exit 126; }
                    exec /system/bin/sh -c '$quoted'"""
                runShell(ProcessBuilder("su", "-c", script))
            }
            DeviceTool.SHIZUKU -> runShizuku(command, uid)
        }
    }

    private fun runShizuku(command: String, uid: Int): String {
        val connection = synchronized(this) {
            check(!closed) { "设备桥已停止" }
            binding?.takeIf { it.alive } ?: ShizukuBinding(context).also {
                Shizuku.bindUserService(it.args, it)
                binding = it
            }
        }
        val shell = try {
            connection.service.get(10, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            synchronized(this) {
                if (binding === connection) disconnect()
            }
            throw TimeoutException("Shizuku 连接超时")
        }
        check(shizukuUid() == uid) { "Shizuku 身份已变更" }
        DeviceTool.SHIZUKU.checkAccess(enabled(), uid)
        return shell.execute(command, uid)
    }

    private fun disconnect() {
        val connection = binding ?: return
        binding = null
        runCatching { Shizuku.unbindUserService(connection.args, connection, true) }
    }

    @Synchronized
    override fun close() {
        closed = true
        disconnect()
    }
}

private class ShizukuBinding(context: Context) : ServiceConnection {
    val args = Shizuku.UserServiceArgs(ComponentName(context, ShizukuShellService::class.java))
        .processNameSuffix("device_shell").daemon(false)
    val service = CompletableFuture<IShizukuShell>()
    @Volatile private var disconnected = false
    val alive get() = !disconnected && service.getNow(null)?.asBinder()?.isBinderAlive != false

    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
        service.complete(IShizukuShell.Stub.asInterface(binder))
    }

    override fun onServiceDisconnected(name: ComponentName) {
        disconnected = true
        service.completeExceptionally(IllegalStateException("Shizuku 已断开"))
    }
}

@Keep
class ShizukuShellService : IShizukuShell.Stub() {
    override fun execute(command: String, expectedUid: Int): String {
        check(Process.myUid() == expectedUid && (expectedUid == 0 || expectedUid == 2000))
        validateCommand(command)
        return try {
            runShell(ProcessBuilder("/system/bin/sh", "-c", command))
        } catch (e: Exception) {
            throw IllegalStateException(e.message ?: "Shizuku 执行失败")
        }
    }

    override fun destroy() = kotlin.system.exitProcess(0)
}
