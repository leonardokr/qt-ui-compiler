package com.ziondev.qtui.services

import com.ziondev.qtui.utils.PlatformUtils
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class UicCommandTest {
    @TempDir lateinit var root: Path

    @Test
    fun `binding launchers use the adjacent venv interpreter after relocation`() {
        val scripts = environment()
        val python = interpreter(scripts)
        for (name in listOf("pyuic6", "pyuic5", "pyside6-uic", "pyside2-uic")) {
            val launcher = Files.writeString(scripts.resolve(name + PlatformUtils.executableExtension), "old interpreter path")
            assertThat(UicCommand.resolve(launcher.toString())).containsExactly(python.toString(), launcher.toString())
        }
    }

    @Test
    fun `native Qt and custom executables keep direct execution`() {
        val scripts = environment()
        interpreter(scripts)
        for (name in listOf("uic", "custom-compiler")) {
            val launcher = Files.createFile(scripts.resolve(name + PlatformUtils.executableExtension))
            assertThat(UicCommand.resolve(launcher.toString())).containsExactly(launcher.toString())
        }
    }

    @Test
    fun `global binding launchers keep their original interpreter selection`() {
        val scripts = Files.createDirectories(root.resolve("global/Scripts"))
        interpreter(scripts)
        val launcher = Files.createFile(scripts.resolve("pyuic6.exe"))
        assertThat(UicCommand.resolve(launcher.toString())).containsExactly(launcher.toString())
    }

    @Test
    fun `venv without an interpreter preserves original command`() {
        val scripts = environment()
        val launcher = Files.createFile(scripts.resolve("pyside6-uic" + PlatformUtils.executableExtension))
        assertThat(UicCommand.resolve(launcher.toString())).containsExactly(launcher.toString())
    }

    @Test
    fun `bare system commands do not infer a virtual environment`() {
        assertThat(UicCommand.resolve("pyuic6")).containsExactly("pyuic6")
    }

    private fun environment(): Path {
        val environment = Files.createDirectories(root.resolve("moved project/.venv"))
        Files.writeString(environment.resolve("pyvenv.cfg"), "command = /old/project/.venv")
        return Files.createDirectories(environment.resolve(PlatformUtils.scriptsDir))
    }

    private fun interpreter(scripts: Path): Path {
        val python = Files.createFile(scripts.resolve("python" + PlatformUtils.executableExtension))
        check(python.toFile().setExecutable(true) || PlatformUtils.isWindows)
        return python
    }
}
