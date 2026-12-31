package io.github.xc3qaq.opencodefold.port

import android.content.Context
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Process
import java.io.Closeable
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.Semaphore
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal class DeviceBridge(context: Context) : Closeable {
    val name = "foldcode-" + UUID.randomUUID()
    private val server = LocalServerSocket(name)
    private val shell = DeviceShell(context)
    private val clients = Semaphore(32)
    private val commands = ThreadPoolExecutor(4, 4, 0, TimeUnit.MILLISECONDS, ArrayBlockingQueue(32)) {
        Thread(it, "device-exec").apply { isDaemon = true }
    }
    @Volatile private var closed = false

    fun start(context: Context, root: File) {
        val plugin = File(root, "root/.config/opencode/plugins/foldcode-device.js")
        plugin.parentFile!!.mkdirs()
        val source = context.assets.open("foldcode-device.js").bufferedReader().use { it.readText() }
        if (!plugin.exists() || plugin.readText() != source) {
            val temp = File.createTempFile("foldcode", ".tmp", plugin.parentFile)
            temp.writeText(source)
            check(temp.renameTo(plugin))
        }
        thread(isDaemon = true, name = "device-bridge") {
            while (!closed) {
                val client = try { server.accept() } catch (_: IOException) { break }
                val uid = runCatching { client.peerCredentials.uid }.getOrNull()
                if (closed || uid != Process.myUid()) {
                    runCatching { client.close() }
                    continue
                }
                clients.acquire()
                thread(isDaemon = true, name = "device-command") {
                    try {
                        client.use { handle(it) }
                    } catch (_: IOException) {
                        return@thread
                    } finally {
                        clients.release()
                    }
                }
            }
        }
    }

    private fun handle(client: LocalSocket) {
        client.soTimeout = 5000
        val input = DataInputStream(client.inputStream)
        val response = try {
            val size = input.readInt()
            require(size in 1..131080)
            val request = ByteArray(size).also { input.readFully(it) }.toString(Charsets.UTF_8)
            val tool = DeviceTool.valueOf(request.substringBefore('\n'))
            check(!closed)
            val job = object : FutureTask<String>({ shell.execute(tool, request.substringAfter('\n', "")) }) {
                override fun done() {
                    runCatching { client.shutdownInput() }
                }
            }
            client.soTimeout = 0
            commands.execute(job)
            try {
                input.read()
                if (!job.isDone) return
                "OK\n" + job.get()
            } finally {
                if (job.cancel(true)) commands.remove(job)
            }
        } catch (_: RejectedExecutionException) {
            "设备桥已停止"
        } catch (e: Exception) {
            e.cause?.message ?: e.message ?: "设备命令执行失败"
        }
        client.outputStream.write(response.toByteArray())
    }

    override fun close() {
        closed = true
        commands.shutdownNow().forEach { (it as FutureTask<*>).cancel(false) }
        shell.close()
        server.close()
    }
}
