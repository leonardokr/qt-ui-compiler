package com.ziondev.qtui.utils

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class PathResolverTest {
    @Test
    fun `absolute paths stay absolute in relative mode`(@TempDir root: Path) {
        val executable = root.resolve("tools/pyuic6").toAbsolutePath()
        assertThat(PathResolver.resolve(executable.toString(), root.resolve("project").toString(), true))
            .isEqualTo(executable)
    }

    @Test
    fun `relative paths resolve against project and normalize`(@TempDir root: Path) {
        assertThat(PathResolver.resolve("tools/../.venv", root.toString(), true)).isEqualTo(root.resolve(".venv"))
    }

    @Test
    fun `without project context relative paths remain relative`() {
        assertThat(PathResolver.resolve(".venv", null, true)).isEqualTo(Path.of(".venv"))
        assertThat(PathResolver.resolve(".venv", "unused", false)).isEqualTo(Path.of(".venv"))
    }
}
