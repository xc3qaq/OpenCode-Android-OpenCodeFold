package io.github.xc3qaq.opencodefold.port

import android.content.Context
import android.os.Build
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketException
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.CancellationException

private const val MIB = 1048576L
fun mib(bytes: Long) = "%.1f MiB".format(bytes.toDouble() / MIB)

class RuntimeInstall(private val context: Context) {
    private val preferences = context.getSharedPreferences("runtime",Context.MODE_PRIVATE)
    var mirror: Boolean
        get() = preferences.getBoolean("mirror",false)
        set(value) { preferences.edit().putBoolean("mirror",value).apply() }

    private val folder = File(context.filesDir, "runtime-download")
    private val root = File(context.filesDir, "ubuntu")
    private val stage = File(context.filesDir, "stage")
    private val updates = File(context.filesDir, "runtime-update")
    private class Part(val name: String, val officialUrl: String, val mirrorUrl: String, val fallback: String, val size: Long, val hash: String, val links: Map<String, String>, val entry: String?, val strip: Int, val file: File)
    private val parts = context.assets.open("runtime.json").bufferedReader().use {
        val list = JSONArray(it.readText())
        List(list.length()) { i ->
            val a = list.getJSONObject(i)
            val name = a.getString("name")
            val links = mutableMapOf<String, String>()
            val linkObj = a.optJSONObject("links")
            if (linkObj != null) for (key in linkObj.keys()) links[key] = linkObj.getString(key)
            Part(name, a.getString("url"), a.getString("mirror"), a.optString("fallback", a.getString("url")), a.getLong("size"), a.getString("sha256"), links, a.optString("entry", null)?.takeIf { it.isNotEmpty() }, a.optInt("strip", 0), File(folder, name))
        }
    }
    private val receipts = context.getSharedPreferences("runtime-hashes", Context.MODE_PRIVATE)
    private val fingerprints = context.assets.open("runtime-hashes.json").bufferedReader().use { JSONObject(it.readText()) }
    private val programs = linkedMapOf(
        "ubuntu.gz" to "usr/bin/bash",
        "tools.tgz" to "usr/local/bin/rg",
        "git.deb" to "usr/bin/git",
        "cli.tgz" to "usr/local/bin/opencode"
    )
    internal val hashes = programs.keys.associateWith { name ->
        if (name == "tools.tgz") fingerprints.getString("toolsSha256") else parts.single { it.name == name }.hash
    }
    val cliVersion = parts.single { it.name == "cli.tgz" }.officialUrl.substringAfterLast("cli-linux-arm64-").removeSuffix(".tgz")
    val ubuntuVersion = parts.single { it.name == "ubuntu.gz" }.officialUrl.substringAfterLast("ubuntu-base-").substringBefore("-base-")
    val gitVersion = parts.single { it.name == "git.deb" }.officialUrl.substringAfterLast("/git_").substringBeforeLast("_")
    val description get() = "Ubuntu $ubuntuVersion · OpenCode $cliVersion"

    private fun label(part: Part) = when (part.name) {
        "ubuntu.gz" -> "Ubuntu"
        "git.deb" -> "Git"
        else -> "OpenCode"
    }
    private val versions = mapOf("ubuntu.gz" to ubuntuVersion, "git.deb" to gitVersion, "cli.tgz" to cliVersion)

    internal fun updateSources(changes: List<String>): List<String> {
        val downloads = parts.filter { it.name in changes }
        return listOf(false, true).map { accelerated ->
            downloads.map { part ->
                URL(if (accelerated) part.mirrorUrl else part.officialUrl).host
            }.distinct().joinToString(" · ")
        }
    }

    internal fun updateRows(changes: List<String>): List<Pair<String, String>> {
        val downloads = parts.filter { it.name in changes }
        val rows = downloads.map { part ->
            val old = if (File(root, programs.getValue(part.name)).isFile) {
                receipts.getString("version.${part.name}", null) ?: "未记录"
            } else "未安装"
            label(part) to "$old → ${versions.getValue(part.name)}"
        }
        val remaining = downloads.sumOf { part ->
            val tag = File(folder, part.name + ".sha")
            val bytes = part.file.length()
            if (bytes <= part.size && tag.isFile && tag.readText() == part.hash) part.size - bytes else part.size
        }
        return rows + ("需下载" to mib(remaining))
    }

    internal fun confirm(changes: List<String>) {
        val editor = receipts.edit()
        for (name in changes) editor.putString("confirmed.$name", hashes.getValue(name))
        editor.apply()
    }

    val downloadSize get() = parts.sumOf { it.size }
    val available get() = context.filesDir.usableSpace
    val installed get() = root.isDirectory
    val needsUpdate get() = installed && (updates.exists() || hashes.any { (name, hash) ->
        !File(root, programs.getValue(name)).isFile || receipts.getString(name, hash) != hash
    })
    internal val needsCheck get() = installed && (needsUpdate || hashes.keys.any { !receipts.contains(it) })
    val partial get() = parts.any { it.file.length() > 0 }
    val compatible get() = "arm64-v8a" in Build.SUPPORTED_ABIS
    private var last = 0L

    private fun record(name: String, hash: String = hashes.getValue(name)) {
        val editor = receipts.edit().putString(name, hash).remove("confirmed.$name")
        editor.putString("version.$name", versions[name]?.takeIf { hashes[name] == hash })
        check(editor.commit()) { "无法保存运行环境版本" }
    }

    internal fun pending(): List<String> {
        if (!installed) return hashes.keys.toList()
        return hashes.keys.filter { name ->
            if (!File(root, programs.getValue(name)).isFile) return@filter true
            val saved = receipts.getString(name, null)
            if (saved != null) {
                if (saved != hashes.getValue(name)) return@filter true
                if (versions[name] != receipts.getString("version.$name", null)) record(name)
                return@filter false
            }
            // 旧版未保存安装记录，首次升级时核对已解压文件。
            val files = fingerprints.getJSONObject(name)
            val matches = files.keys().asSequence().all { path ->
                val file = File(root, path)
                file.isFile && sha256(file) == files.getString(path)
            }
            if (matches) record(name)
            !matches
        }
    }

    private fun finishUpdate() {
        val entries = checkNotNull(updates.listFiles()) { "无法读取更新目录" }
        if (entries.isNotEmpty()) {
            val payload = entries.single()
            val name = payload.name.substringBeforeLast('.')
            val hash = payload.name.substringAfterLast('.')
            val program = checkNotNull(programs[name]) { "无法识别待恢复的组件" }
            check(hash.matches(Regex("[0-9a-f]{64}"))) { "更新记录损坏" }
            mergeRuntimeFiles(payload, root, ubuntu = name == "ubuntu.gz")
            check(File(root, program).isFile) { "缺少 $program" }
            record(name, hash)
            parts.singleOrNull { it.name == name && it.hash == hash }?.clean()
            Files.move(payload.toPath(), stage.toPath(), StandardCopyOption.ATOMIC_MOVE)
        }
        check(updates.delete()) { "无法清理更新目录" }
        clearStage()
    }

    private fun clearStage() {
        if (stage.exists()) Files.walk(stage.toPath()).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) }
        }
    }

    fun install(
        report: (Int, String) -> Unit,
        monitor: SlowDownloadMonitor? = null,
        isCancelled: () -> Boolean = { false },
        onConnection: (HttpURLConnection?) -> Unit = {}
    ): List<String> {
        val update = installed
        if (updates.exists()) {
            check(update) { "原运行环境缺失，无法恢复更新" }
            report(0, "正在恢复上次更新")
            finishUpdate()
            folder.delete()
        }
        val changes = pending()
        if (changes.isEmpty()) return emptyList()
        val downloads = parts.filter { it.name in changes }
        if (update && downloads.any { receipts.getString("confirmed.${it.name}", null) != it.hash }) {
            return downloads.map { it.name }
        }
        if (update) report(0, "正在准备更新文件")
        check(compatible) { "此版本需要 ARM64 设备" }
        clearStage()
        val reserve = if (!update) 690 else changes.maxOf {
            when (it) {
                "cli.tgz" -> 320
                "ubuntu.gz" -> 160
                else -> 48
            }
        }
        val required = reserve * MIB + downloads.sumOf { it.size - it.file.length().coerceAtMost(it.size) }
        check(available >= required) { "空间不足，请至少留出 ${mib(required)}" }
        val total = downloads.sumOf { it.size }
        var offset = 0L
        fun progress(bytes: Long) = ((offset + bytes) * 74 / total).toInt()
        if (downloads.isNotEmpty()) {
            check(folder.isDirectory || folder.mkdirs())
            monitor?.startSession()
        }
        for (part in downloads) {
            if (isCancelled()) throw CancellationException()
            val tag = File(folder, part.name + ".sha")
            if (part.file.length() > 0 && (part.file.length() > part.size || !tag.isFile || tag.readText() != part.hash)) {
                part.file.delete()
            }
            if (part.file.length() != part.size) {
                tag.writeText(part.hash)
                val name = label(part)
                for (attempt in 0..2) {
                    if (isCancelled()) throw CancellationException()
                    if (attempt > 0) monitor?.onTimeout()
                    val n = progress(part.file.length())
                    val backup = part.fallback.takeIf { mirror && attempt > 0 }
                    val note = when {
                        backup != null -> "正在连接 $name 备用线路"
                        attempt > 0 -> "正在重试 $name 下载 ($attempt/2)"
                        else -> "正在连接 $name 下载源"
                    }
                    report(n, note)
                    try {
                        download(part, backup ?: (if (mirror) part.mirrorUrl else part.officialUrl), { bytes, text -> report(progress(bytes), text) },
                            monitor, isCancelled, onConnection)
                        break
                    } catch (e: java.io.IOException) {
                        if (isCancelled()) throw CancellationException()
                        if (attempt == 2) throw IllegalStateException("$name 下载中断，请切换下载源或重试。",e)
                        val sleepMs = 1000L * (attempt + 1)
                        var waited = 0L
                        while (waited < sleepMs) {
                            if (isCancelled()) throw CancellationException()
                            Thread.sleep(100L)
                            waited += 100
                        }
                    }
                }
            }
            val n = progress(part.file.length())
            report(n, "正在校验 ${label(part)}")
            verify(part)
            offset += part.size
        }
        monitor?.endDownload()
        for (name in changes) {
            if (isCancelled()) throw CancellationException()
            if (!stage.exists()) check(stage.mkdir())
            val part = downloads.singleOrNull { it.name == name }
            when (name) {
                "ubuntu.gz" -> {
                    report(78, "正在解压 Ubuntu")
                    extract(requireNotNull(part).file.inputStream(), stage, links = part.links)
                }
                "tools.tgz" -> {
                    report(82, "正在解压工具包")
                    extract(context.assets.open(name), stage)
                }
                "git.deb" -> {
                    report(85, "正在安装 Git")
                    installGit(requireNotNull(part).file, update)
                }
                "cli.tgz" -> {
                    report(88, "正在安装 OpenCode $cliVersion")
                    val bin = File(stage, "usr/local/bin")
                    bin.mkdirs()
                    extract(requireNotNull(part).file.inputStream(), bin, entry = part.entry, strip = part.strip)
                }
            }
            val path = programs.getValue(name)
            check(File(stage, path).isFile) { "缺少 $path" }
            if (isCancelled()) throw CancellationException()
            if (update) {
                // 只有完整解压的组件才进入可恢复的合并阶段。
                check(updates.mkdir()) { "无法创建更新目录" }
                val payload = File(updates, "$name.${hashes.getValue(name)}")
                Files.move(stage.toPath(), payload.toPath(), StandardCopyOption.ATOMIC_MOVE)
                finishUpdate()
            }
        }
        if (!update) {
            File(stage,"workspace").mkdirs()
            check(stage.renameTo(root)) { "无法启用运行环境" }
            changes.forEach(::record)
            downloads.forEach { it.clean() }
        }
        folder.delete()
        return emptyList()
    }

    private fun Part.clean() {
        file.delete()
        File(folder, "$name.sha").delete()
    }

    private fun installGit(deb: File, update: Boolean) {
        val launcher = File(context.applicationInfo.nativeLibraryDir, "libtawcroot.so")
        val log = File(context.cacheDir, "git-install.log")
        val base = if (update) root else stage
        val args = mutableListOf(launcher.path, "-s", "-r", base.path, "-b", "/dev:/dev", "-b", "/proc:/proc")
        if (update) args.addAll(listOf("-b", "${stage.path}:/tmp"))
        val dest = if (update) "/tmp" else "/"
        args.addAll(listOf("--", "/bin/sh", "-ec", "cd /; dpkg-deb -x - $dest; $dest/usr/bin/git --version"))
        val process = ProcessBuilder(args)
            .directory(base).redirectInput(deb).redirectErrorStream(true).redirectOutput(log).apply {
                environment().clear()
                environment()["PATH"] = "/usr/bin:/bin"
                environment()["TMPDIR"] = context.cacheDir.path
            }.start()
        check(process.waitFor() == 0) { "Git 安装失败：${log.readText().take(350)}" }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.forEachBlock(131072) { data, size -> digest.update(data, 0, size) }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun verify(part: Part) {
        if (sha256(part.file) != part.hash) {
            part.file.delete()
            error("${label(part)} 校验失败，请重新获取")
        }
    }

    private fun download(
        part: Part,
        url: String,
        report: (Long, String) -> Unit,
        monitor: SlowDownloadMonitor?,
        isCancelled: () -> Boolean,
        onConnection: (HttpURLConnection?) -> Unit
    ) {
        val start = part.file.length()
        val http = URL(url).openConnection() as HttpURLConnection
        onConnection(http)
        try {
            http.connectTimeout = 15000
            http.setRequestProperty("User-Agent","OpenCodeFold/0.2 (Android)")
            http.readTimeout = 15000
            http.setRequestProperty("Accept-Encoding", "identity")
            if (start > 0) http.setRequestProperty("Range", "bytes=$start-")
            val status = http.responseCode
            if (status == 416) {
                part.file.delete()
                throw java.io.IOException("Range rejected")
            }
            if (status !in listOf(200,206)) throw java.io.IOException("HTTP $status")
            if (http.contentType?.startsWith("text/") == true) throw java.io.IOException("下载源未返回安装包")
            if (status == 206 && http.getHeaderField("Content-Range")?.startsWith("bytes $start-") != true) {
                throw java.io.IOException("下载源分段响应异常")
            }
            monitor?.onConnected()
            http.inputStream.use { copy(it, part, status == 206, report, monitor, isCancelled) }
        } catch (e: SocketException) {
            monitor?.onTimeout()
            throw e
        } finally {
            onConnection(null)
            http.disconnect()
        }
    }

    private fun copy(
        input: InputStream,
        part: Part,
        append: Boolean,
        report: (Long,String) -> Unit,
        monitor: SlowDownloadMonitor? = null,
        isCancelled: () -> Boolean = { false }
    ) {
        var done = if (append) part.file.length() else 0L
        val initial = done
        val start = SystemClock.elapsedRealtime()
        val buf = ByteArray(131072)
        java.io.FileOutputStream(part.file, append).use { out ->
            while (true) {
                if (isCancelled()) throw CancellationException()
                val n = input.read(buf)
                if (n < 0) break
                if (done + n > part.size) throw java.io.IOException("组件大小异常")
                out.write(buf,0,n)
                done += n
                monitor?.onBytes(n.toLong())
                val now = SystemClock.elapsedRealtime()
                if (now - last >= 200 || done == part.size) {
                    last = now
                    val rate = (done-initial)*1000/(now-start).coerceAtLeast(1)
                    val speed = if (rate < MIB) "${rate/1024} KiB" else mib(rate)
                    report(done, "下载 ${label(part)} · ${mib(done)} / ${mib(part.size)} · $speed/s")
                }
            }
        }
        if (done != part.size) throw java.io.IOException("文件不完整，请重试")
    }

    private fun extract(stream: InputStream, into: File, links: Map<String, String> = emptyMap(), entry: String? = null, strip: Int = 0) {
        val log = File(context.cacheDir,"tar.log")
        stream.use { src ->
            val args = mutableListOf("/system/bin/tar","-xzf","-","-C",into.path,"-o")
            if (strip > 0) args.add("--strip-components=$strip")
            links.keys.forEach { args.add("--exclude=$it") }
            if (entry != null) args.add(entry)
            val tar = ProcessBuilder(*args.toTypedArray()).redirectError(log).start()
            try {
                tar.outputStream.use { src.copyTo(it,131072) }
                check(tar.waitFor() == 0) { log.readText().take(350) }
            } finally {
                if (tar.isAlive) tar.destroy()
            }
        }
        // Android SELinux 禁止在应用私有目录创建硬链接，按清单改为独立副本
        for ((dst, src) in links) {
            val target = File(into, src)
            check(target.isFile) { "缺少 $src" }
            val link = File(into, dst)
            Files.copy(target.toPath(), link.toPath(), StandardCopyOption.REPLACE_EXISTING)
            link.setReadable(true, false)
            link.setWritable(true, true)
            link.setExecutable(target.canExecute(), false)
        }
    }
}
