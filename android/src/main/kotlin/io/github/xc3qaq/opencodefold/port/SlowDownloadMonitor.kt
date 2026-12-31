package io.github.xc3qaq.opencodefold.port

import java.util.Locale
import java.util.TimeZone

class SlowDownloadMonitor(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val tzId: String = TimeZone.getDefault().id,
    private val language: String = Locale.getDefault().language,
    private val country: String = Locale.getDefault().country
) {
    private val samples = mutableListOf<LongArray>()
    private var startMs = 0L
    private var lastByteMs = 0L
    private var totalBytes = 0L
    private var stallMs = 0L
    private var timeouts = 0
    private var inDownload = false
    private var dismissed = false

    companion object {
        private const val MIB_PER_SEC = 1024L * 1024L
        private const val SLOW_WINDOW_MS = 25_000L
        private const val PROMPT_AT_MS = 30_000L
        private const val RECENT_WINDOW_MS = 5_000L
        private const val STALL_GAP_MIN_MS = 1_500L
        private const val STALL_TOTAL_MIN_MS = 5_000L
    }

    val isMainlandChina: Boolean
        get() = (tzId == "Asia/Shanghai" || tzId == "Asia/Urumqi") && language == "zh" && country == "CN"

    @Synchronized
    fun startSession() {
        val now = clockMs()
        startMs = now
        lastByteMs = now
        totalBytes = 0L
        stallMs = 0L
        timeouts = 0
        samples.clear()
        inDownload = true
        dismissed = false
    }

    @Synchronized
    fun onConnected() {
        if (inDownload) lastByteMs = clockMs()
    }

    @Synchronized
    fun onBytes(n: Long) {
        if (!inDownload || n <= 0) return
        val now = clockMs()
        val gap = now - lastByteMs
        if (gap >= STALL_GAP_MIN_MS) stallMs += gap
        lastByteMs = now
        totalBytes += n
        samples.add(longArrayOf(now, totalBytes))
        prune(now)
    }

    @Synchronized
    fun onTimeout() {
        if (inDownload) timeouts++
    }

    @Synchronized
    fun endDownload() {
        inDownload = false
    }

    @Synchronized
    fun dismiss() {
        dismissed = true
    }

    @Synchronized
    fun shouldPrompt(isMirror: Boolean): Boolean {
        if (!isMainlandChina || isMirror || dismissed || !inDownload) return false
        val now = clockMs()
        val elapsed = now - startMs
        if (elapsed < PROMPT_AT_MS || elapsed <= SLOW_WINDOW_MS) return false
        prune(now)
        if (windowRateLocked(now - SLOW_WINDOW_MS, now) > MIB_PER_SEC) return false
        if (windowRateLocked(now - RECENT_WINDOW_MS, now) > MIB_PER_SEC) return false
        val curStall = (now - lastByteMs).coerceAtLeast(0L)
        val effectiveStall = stallMs + (if (curStall >= STALL_GAP_MIN_MS) curStall else 0L)
        return effectiveStall >= STALL_TOTAL_MIN_MS || timeouts > 0
    }

    private fun prune(now: Long) {
        val cutoff = now - SLOW_WINDOW_MS - 1_000L
        while (samples.size >= 2 && samples[1][0] < cutoff) samples.removeAt(0)
    }

    private fun windowRateLocked(cutoffMs: Long, now: Long): Long {
        if (samples.isEmpty()) return 0L
        var base = samples[0]
        for (i in samples.indices.reversed()) {
            if (samples[i][0] <= cutoffMs) {
                base = samples[i]
                break
            }
        }
        val dt = (now - base[0]).coerceAtLeast(1L)
        return (totalBytes - base[1]) * 1000L / dt
    }
}
