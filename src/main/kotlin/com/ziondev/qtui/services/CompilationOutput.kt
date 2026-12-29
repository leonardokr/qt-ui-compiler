package com.ziondev.qtui.services

import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

internal object CompilationOutput {
    fun resolve(input: Path, pattern: String, projectRoot: Path, executable: String): Path {
        val name = input.fileName.toString().substringBeforeLast('.')
        val tool = Paths.get(executable).fileName.toString().lowercase()
            .removeSuffix(".exe").removeSuffix(".cmd").removeSuffix(".bat")
        val extension = if (tool in setOf("uic", "uic5", "uic6", "uic-qt5", "uic-qt6")) "h" else "py"
        if (pattern.isBlank()) return input.resolveSibling("$name.$extension").toAbsolutePath().normalize()

        val expanded = pattern.replace("\$1", name)
        var destination = projectRoot.resolve(expanded).toAbsolutePath().normalize()
        if (!pattern.contains("\$1") && (
                pattern.endsWith('/') || pattern.endsWith('\\') || Files.isDirectory(destination) ||
                    !destination.fileName.toString().contains('.')
                )) {
            destination = destination.resolve("$name.$extension")
        }
        return destination
    }

    fun publish(temporary: Path, destination: Path) {
        try {
            Files.move(temporary, destination, ATOMIC_MOVE, REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporary, destination, REPLACE_EXISTING)
        }
    }
}
