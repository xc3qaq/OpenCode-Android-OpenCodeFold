package io.github.xc3qaq.opencodefold.port

import android.content.Context
import android.content.res.AssetManager
import android.os.SystemClock
import android.system.Os
import android.util.Log
import com.github.luben.zstd.ZstdInputStream
import java.io.File
import java.security.DigestOutputStream
import java.security.MessageDigest

internal object DesktopEngine {
    private var ready: File? = null

    @Synchronized
    fun prepare(context: Context, onExtract: () -> Unit = {}): File {
        ready?.takeIf { it.isFile }?.let { return it }
        val start = SystemClock.elapsedRealtime()
        val file = File(context.noBackupFilesDir, "libopencode_desktop.so")
        if (!file.exists()) File(context.codeCacheDir, file.name).renameTo(file)
        val expected = context.assets.open("desktop.sha256").use { it.readBytes() }
        val digest = MessageDigest.getInstance("SHA-256")
        if (file.isFile) file.forEachBlock(262144) { data, size -> digest.update(data, 0, size) }
        val cached = file.isFile && digest.digest().contentEquals(expected)
        if (!cached) {
            onExtract()
            val temp = File(file.parentFile, "desktop.so.part")
            temp.delete()
            try {
                temp.outputStream().use { out ->
                    check(temp.setReadOnly()) { "无法保护桌面引擎文件" }
                    context.assets.open("desktop.so.zst", AssetManager.ACCESS_STREAMING).use { input ->
                        ZstdInputStream(input).use { it.copyTo(DigestOutputStream(out, digest), 262144) }
                    }
                }
                check(digest.digest().contentEquals(expected)) { "桌面引擎校验失败" }
                Os.rename(temp.path, file.path)
            } finally {
                temp.delete()
            }
        }
        ready = file
        Log.i("OpenCodePort", "桌面引擎${if (cached) "复用" else "解压"} ${SystemClock.elapsedRealtime() - start} ms")
        return file
    }
}
