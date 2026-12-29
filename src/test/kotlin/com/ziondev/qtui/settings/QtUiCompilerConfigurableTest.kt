package com.ziondev.qtui.settings

import com.intellij.openapi.project.Project
import com.ziondev.qtui.QtUiCompilerBundle
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class QtUiCompilerConfigurableTest {
    @TempDir lateinit var root: Path

    @BeforeEach
    fun setUp() {
        mockkObject(QtUiCompilerBundle, QtUiCompilerSettings.Companion)
        every { QtUiCompilerBundle.message("settings.displayName") } returns "Qt UI Compiler"
        every { QtUiCompilerSettings.getInstance(any()) } returns QtUiCompilerSettings()
    }

    @AfterEach
    fun tearDown() = unmockkObject(QtUiCompilerBundle, QtUiCompilerSettings.Companion)

    @Test
    fun `relative compiler paths are validated against the selected project`() {
        val first = Files.createDirectories(root.resolve("first"))
        val second = Files.createDirectories(root.resolve("second"))
        val compiler = Files.writeString(second.resolve("compiler"), "")
        compiler.toFile().setExecutable(true)
        val firstConfigurable = QtUiCompilerConfigurable(project(first))
        val secondConfigurable = QtUiCompilerConfigurable(project(second))

        assertThat(firstConfigurable.validateUicPath("compiler").isValid).isFalse()
        assertThat(secondConfigurable.validateUicPath("compiler").isValid).isTrue()
    }

    private fun project(path: Path): Project = mockk { every { basePath } returns path.toString() }
}
