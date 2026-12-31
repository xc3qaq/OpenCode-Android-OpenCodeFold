package io.github.xc3qaq.opencodefold.port

import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files

class ContainerPathResolver(
    private val rootDir: File,
    private val docsDir: File,
    private val docsVirtualPath: String,
    private val sdcardDir: File = File("/storage/emulated/0"),
    private val sdcardEnabled: Boolean = true,
) {
    data class Resolved(val virtualPath: String, val file: File)

    private val docsSegments = splitPath(docsVirtualPath)

    companion object {
        private val kernelPaths = setOf("proc", "sys", "dev")

        fun splitPath(path: String): List<String> =
            path.split('/').filter { it.isNotEmpty() && it != "." }

        fun normalizeDocumentId(raw: String): String {
            val out = mutableListOf<String>()
            for (seg in raw.split('/')) {
                when (seg) {
                    "", "." -> Unit
                    ".." -> if (out.isNotEmpty()) out.removeAt(out.size - 1)
                    else -> out.add(seg)
                }
            }
            return "/" + out.joinToString("/")
        }

        fun isKernelPath(documentId: String): Boolean {
            val first = splitPath(documentId).firstOrNull()
            return first in kernelPaths
        }
    }

    fun normalize(raw: String): String = normalizeDocumentId(raw)

    fun resolve(documentId: String): Resolved {
        val queue = ArrayDeque(splitPath(documentId))
        val current = mutableListOf<String>()
        var hops = 0
        while (queue.isNotEmpty()) {
            if (++hops > 64) throw FileNotFoundException("Too many symbolic links: $documentId")
            val seg = queue.removeFirst()
            if (seg == "..") {
                if (current.isNotEmpty()) current.removeAt(current.size - 1)
                continue
            }
            val candidate = current + seg
            val virtualPath = "/" + candidate.joinToString("/")
            if (isKernelPath(virtualPath)) throw FileNotFoundException("Pseudo filesystem not exposed: $virtualPath")
            val hostFile = mapToHost(candidate)
            if (Files.isSymbolicLink(hostFile.toPath())) {
                val target = Files.readSymbolicLink(hostFile.toPath()).toString()
                if (target.startsWith('/')) current.clear()
                val targetParts = target.split('/').filter { it.isNotEmpty() && it != "." }
                queue.addAll(0, targetParts)
            } else {
                current.add(seg)
            }
        }
        val finalVirtual = "/" + current.joinToString("/")
        if (isKernelPath(finalVirtual)) throw FileNotFoundException("Pseudo filesystem not exposed: $finalVirtual")
        val hostFile = mapToHost(current).canonicalFile
        val allowed = listOfNotNull(rootDir.canonicalFile, docsDir.canonicalFile, sdcardDir.canonicalFile.takeIf { sdcardEnabled })
        if (allowed.none { base -> hostFile == base || hostFile.toPath().startsWith(base.toPath()) }) {
            throw FileNotFoundException("Path escapes container: $documentId")
        }
        return Resolved(finalVirtual, hostFile)
    }

    private fun mapToHost(segments: List<String>): File {
        if (sdcardEnabled && segments.firstOrNull() == "sdcard") {
            val rest = segments.drop(1)
            return if (rest.isEmpty()) sdcardDir else File(sdcardDir, rest.joinToString("/"))
        }
        if (docsSegments.isNotEmpty() && segments.size >= docsSegments.size && segments.take(docsSegments.size) == docsSegments) {
            val rest = segments.drop(docsSegments.size)
            return if (rest.isEmpty()) docsDir else File(docsDir, rest.joinToString("/"))
        }
        return if (segments.isEmpty()) rootDir else File(rootDir, segments.joinToString("/"))
    }
}
