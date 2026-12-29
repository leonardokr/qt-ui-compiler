package com.ziondev.qtui.services

import com.ziondev.qtui.settings.QtUiCompilerSettings
import com.ziondev.qtui.utils.PathResolver
import com.ziondev.qtui.utils.PlatformUtils
import java.io.File
import java.nio.file.Paths
import java.util.concurrent.atomic.AtomicReference

internal class UicExecutableResolver(
    private val searchPath: String = System.getenv(PlatformUtils.pathEnvVar).orEmpty(),
    private val pathExtensions: String = System.getenv("PATHEXT") ?: ".EXE;.CMD;.BAT;.COM"
) {
    private data class CachedExecutable(val path: String, val settingsKey: List<String>)
    private val cached = AtomicReference<CachedExecutable?>()

    fun find(projectPath: String, settings: QtUiCompilerSettings.State): String? {
        val key = listOf(settings.virtualEnvironmentPath, settings.uicPath, settings.useRelativePaths.toString(), projectPath)
        cached.get()?.let {
            if (it.settingsKey == key && isExecutable(it.path)) return it.path
        }
        val executable = resolve(projectPath, settings)
        cached.set(executable?.let { CachedExecutable(it, key) })
        return executable
    }

    fun invalidate() { cached.set(null) }

    private fun resolve(projectPath: String, settings: QtUiCompilerSettings.State): String? {
        if (settings.uicPath.isNotBlank()) {
            val custom = PathResolver.resolve(settings.uicPath, projectPath, settings.useRelativePaths).toAbsolutePath().toString()
            if (isExecutable(custom)) return custom
        }
        if (settings.virtualEnvironmentPath.isNotBlank()) {
            val venv = PathResolver.resolve(settings.virtualEnvironmentPath, projectPath, settings.useRelativePaths).toAbsolutePath().toString()
            val candidates = PlatformUtils.getPyQt6Paths(venv) + PlatformUtils.getPySide6Paths(venv) +
                PlatformUtils.getPyQt5Paths(venv) + PlatformUtils.getPySide2Paths(venv)
            candidates.firstOrNull(::isExecutable)?.let { return it }
        }
        val directories = searchPath.split(File.pathSeparator).filter { it.isNotBlank() }.map { it.trim('"') }
        val extensions = if (PlatformUtils.isWindows) {
            listOf("") + pathExtensions.split(';').filter { it.isNotBlank() }
        } else listOf("")
        for (name in PlatformUtils.systemExecutables) {
            for (directory in directories) {
                for (extension in extensions) {
                    val candidate = Paths.get(directory, name + extension).toAbsolutePath().toString()
                    if (isExecutable(candidate)) return candidate
                }
            }
        }
        return null
    }

    private fun isExecutable(path: String): Boolean = File(path).let {
        it.isFile && (PlatformUtils.isWindows || it.canExecute())
    }
}
