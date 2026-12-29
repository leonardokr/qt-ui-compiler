package com.ziondev.qtui.services

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class CompilationOutputTest {
    @TempDir lateinit var root: Path

    @Test
    fun `native uic defaults to header while Python bindings use py`() {
        for (tool in listOf("uic", "uic.exe", "uic-qt6")) {
            assertThat(resolve("", tool)).isEqualTo(root.resolve("window.h"))
        }
        for (tool in listOf("pyuic6", "pyuic5.exe", "pyside6-uic", "pyside2-uic.exe")) {
            assertThat(resolve("", tool)).isEqualTo(root.resolve("window.py"))
        }
    }

    @Test
    fun `explicit header and other file extensions are preserved`() {
        assertThat(resolve("generated/ui_window.h")).isEqualTo(root.resolve("generated/ui_window.h"))
        assertThat(resolve("generated/ui_window.hpp")).isEqualTo(root.resolve("generated/ui_window.hpp"))
    }

    @Test
    fun `directory detection uses project root and works with dotted directories`() {
        Files.createDirectories(root.resolve("generated.v2"))
        assertThat(resolve("generated.v2", "uic")).isEqualTo(root.resolve("generated.v2/window.h"))
        assertThat(resolve("generated/", "uic")).isEqualTo(root.resolve("generated/window.h"))
        assertThat(resolve("generated")).isEqualTo(root.resolve("generated/window.py"))
    }

    @Test
    fun `placeholder and absolute output paths are preserved`() {
        assertThat(resolve("generated/ui_\$1.h")).isEqualTo(root.resolve("generated/ui_window.h"))
        assertThat(resolve(root.resolve("absolute.h").toString())).isEqualTo(root.resolve("absolute.h"))
        assertThat(resolve("\$1")).isEqualTo(root.resolve("window"))
    }

    @Test
    fun `successful publication replaces existing output and removes temporary file`() {
        val destination = Files.writeString(root.resolve("window.py"), "old output")
        val temporary = Files.writeString(root.resolve("temporary.py"), "new output")
        CompilationOutput.publish(temporary, destination)
        assertThat(Files.readString(destination)).isEqualTo("new output")
        assertThat(temporary).doesNotExist()
    }

    private fun resolve(pattern: String, executable: String = "pyuic6"): Path =
        CompilationOutput.resolve(root.resolve("window.ui"), pattern, root, executable)
}
