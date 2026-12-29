package com.ziondev.qtui.services

import com.ziondev.qtui.utils.PlatformUtils
import java.nio.file.Files
import java.nio.file.Paths

internal object UicCommand {
    private val pythonLaunchers = setOf("pyuic6", "pyuic5", "pyside6-uic", "pyside2-uic")

    /** A relocated venv can retain its old interpreter path inside console-script launchers. */
    fun resolve(executable: String): List<String> {
        val launcher = Paths.get(executable)
        val name = launcher.fileName.toString().lowercase().removeSuffix(".exe")
        if (name !in pythonLaunchers) return listOf(executable)
        val scripts = launcher.parent ?: return listOf(executable)
        val environment = scripts.parent ?: return listOf(executable)
        if (!Files.isRegularFile(environment.resolve("pyvenv.cfg"))) return listOf(executable)

        val names = if (PlatformUtils.isWindows) listOf("python.exe") else listOf("python", "python3")
        val python = names.map(scripts::resolve).firstOrNull {
            Files.isRegularFile(it) && (PlatformUtils.isWindows || Files.isExecutable(it))
        } ?: return listOf(executable)

        // CPython executes both text scripts and Windows console-script ZIP launchers.
        return listOf(python.toString(), executable)
    }
}
