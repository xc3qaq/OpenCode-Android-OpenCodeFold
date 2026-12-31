package io.github.xc3qaq.opencodefold.port

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

private val ubuntuReleaseFiles = setOf("etc/cloud/build.info", "etc/os-release", "etc/lsb-release", "etc/debian_version")

internal fun mergeRuntimeFiles(stage: File, root: File, ubuntu: Boolean) {
    val from = stage.toPath()
    val into = root.toPath()
    check(Files.isDirectory(from, NOFOLLOW_LINKS) && Files.isDirectory(into, NOFOLLOW_LINKS)) { "运行环境目录异常" }
    Files.walk(from).use { paths ->
        paths.skip(1).forEach { source ->
            val path = from.relativize(source)
            val target = into.resolve(path)
            if (Files.isDirectory(source, NOFOLLOW_LINKS)) {
                if (!Files.isDirectory(target, NOFOLLOW_LINKS)) Files.createDirectory(target)
            } else if (!ubuntu || path.startsWith("usr") || path.toFile().invariantSeparatorsPath in ubuntuReleaseFiles ||
                !Files.exists(target, NOFOLLOW_LINKS)) {
                Files.move(source, target, ATOMIC_MOVE, REPLACE_EXISTING)
            }
        }
    }
}
