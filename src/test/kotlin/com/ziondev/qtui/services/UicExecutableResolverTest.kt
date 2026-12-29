package com.ziondev.qtui.services

import com.ziondev.qtui.settings.QtUiCompilerSettings
import com.ziondev.qtui.utils.PlatformUtils
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

class UicExecutableResolverTest {
    @TempDir lateinit var root: Path

    @Test
    fun `explicit tool takes precedence over virtual environment and PATH`() {
        val custom = executable(root.resolve("custom tool${PlatformUtils.executableExtension}"))
        val venv = venvTool("pyuic6")
        val system = executable(root.resolve("system/pyuic6${PlatformUtils.executableExtension}"))
        val resolver = UicExecutableResolver(system.parent.toString())
        val settings = QtUiCompilerSettings.State(uicPath = custom.toString())
        assertThat(resolver.find(root.toString(), settings)).isEqualTo(custom.toString())
        Files.delete(custom)
        assertThat(resolver.find(root.toString(), settings)).isEqualTo(venv.toString())
        Files.delete(venv)
        assertThat(Path.of(requireNotNull(resolver.find(root.toString(), settings)))).isEqualTo(system)
    }

    @Test
    fun `venv prefers Qt6 and PyQt then falls back to older bindings`() {
        val qt6 = venvTool("pyuic6")
        val side6 = venvTool("pyside6-uic")
        val qt5 = venvTool("pyuic5")
        val side2 = venvTool("pyside2-uic")
        val resolver = UicExecutableResolver("")
        for (expected in listOf(qt6, side6, qt5, side2)) {
            assertThat(resolver.find(root.toString(), QtUiCompilerSettings.State())).isEqualTo(expected.toString())
            Files.delete(expected)
        }
        assertThat(resolver.find(root.toString(), QtUiCompilerSettings.State())).isNull()
    }

    @Test
    fun `changing settings or project root never reuses another tool`() {
        val first = executable(root.resolve("first/tool${PlatformUtils.executableExtension}"))
        val second = executable(root.resolve("second/tool${PlatformUtils.executableExtension}"))
        val resolver = UicExecutableResolver("")
        val settings = QtUiCompilerSettings.State(uicPath = "tool${PlatformUtils.executableExtension}")
        assertThat(resolver.find(first.parent.toString(), settings)).isEqualTo(first.toString())
        assertThat(resolver.find(second.parent.toString(), settings)).isEqualTo(second.toString())
        settings.uicPath = first.toString()
        settings.useRelativePaths = false
        assertThat(resolver.find(second.parent.toString(), settings)).isEqualTo(first.toString())
    }

    @Test
    fun `invalidating cache discovers a newly configured higher priority tool`() {
        val side6 = venvTool("pyside6-uic")
        val resolver = UicExecutableResolver("")
        val settings = QtUiCompilerSettings.State()
        assertThat(resolver.find(root.toString(), settings)).isEqualTo(side6.toString())
        val qt6 = venvTool("pyuic6")
        resolver.invalidate()
        assertThat(resolver.find(root.toString(), settings)).isEqualTo(qt6.toString())
    }

    @Test
    fun `quoted PATH entries and extension rules find tools with spaces`() {
        val earlier = executable(root.resolve("earlier tools/uic${PlatformUtils.executableExtension}"))
        val preferred = executable(root.resolve("later tools/pyuic6${PlatformUtils.executableExtension}"))
        val path = "\"${earlier.parent}\"${File.pathSeparator}\"${preferred.parent}\""
        val resolver = UicExecutableResolver(path, ".EXE")
        assertThat(Path.of(requireNotNull(resolver.find(root.toString(), QtUiCompilerSettings.State(virtualEnvironmentPath = "")))))
            .isEqualTo(preferred)
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    fun `non executable files are ignored on Unix`() {
        val tool = Files.createDirectories(root.resolve(".venv/bin")).resolve("pyuic6")
        Files.writeString(tool, "not executable")
        assertThat(UicExecutableResolver("").find(root.toString(), QtUiCompilerSettings.State())).isNull()
    }

    private fun venvTool(name: String): Path = executable(root.resolve(".venv/${PlatformUtils.scriptsDir}/$name${PlatformUtils.executableExtension}"))

    private fun executable(path: Path): Path {
        Files.createDirectories(path.parent)
        Files.writeString(path, "tool")
        check(path.toFile().setExecutable(true))
        return path
    }
}
