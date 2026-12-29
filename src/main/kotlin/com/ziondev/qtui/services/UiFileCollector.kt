package com.ziondev.qtui.services

import com.intellij.openapi.vfs.VFileProperty
import com.intellij.openapi.vfs.VirtualFile
import java.nio.file.Path

internal object UiFileCollector {
    fun collect(
        roots: List<VirtualFile>,
        matches: (VirtualFile) -> Boolean,
        excluded: (VirtualFile) -> Boolean,
        checkCanceled: () -> Unit = {}
    ): List<VirtualFile> {
        val pending = java.util.ArrayDeque(roots)
        val visited = mutableSetOf<String>()
        val files = mutableListOf<VirtualFile>()
        while (pending.isNotEmpty()) {
            checkCanceled()
            val file = pending.removeFirst()
            if (!file.isValid || !visited.add(file.path) || excluded(file)) continue
            if (file.isDirectory) {
                if (!file.`is`(VFileProperty.SYMLINK)) pending.addAll(file.children.toList())
            } else if (matches(file)) {
                files.add(file)
            }
        }
        return files
    }

    /** Do not allow two inputs to share a destination or overwrite another input. */
    fun conflictingOutputs(inputs: List<Path>, outputs: List<Path>): Set<Path> {
        val inputPaths = inputs.toSet()
        val duplicates = outputs.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        return duplicates + outputs.filter { it in inputPaths }
    }
}
