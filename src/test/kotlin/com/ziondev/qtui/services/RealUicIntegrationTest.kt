package com.ziondev.qtui.services

import com.intellij.execution.configurations.GeneralCommandLine
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

@EnabledIfEnvironmentVariable(named = "QT_UI_COMPILER_UIC", matches = ".+")
class RealUicIntegrationTest {
    @TempDir lateinit var root: Path

    @Test
    fun `installed compiler generates output using paths with spaces`() {
        val project = Files.createDirectories(root.resolve("project with spaces"))
        val input = Files.writeString(project.resolve("window.ui"), """
            <?xml version="1.0" encoding="UTF-8"?>
            <ui version="4.0">
              <class>Form</class>
              <widget class="QWidget" name="Form"/>
              <resources/>
              <connections/>
            </ui>
        """.trimIndent())
        val executable = System.getenv("QT_UI_COMPILER_UIC")
        val output = CompilationOutput.resolve(input, "", project, executable)
        val temporary = Files.createTempFile(project, ".qt-ui-", ".tmp")
        CompilerProcessRunner().use { runner ->
            val result = runner.run {
                GeneralCommandLine(UicCommand.resolve(executable)).withParameters("-o", temporary.toString(), input.toString()).createProcess()
            }
            assertThat(result.exitCode).withFailMessage("%s", result.stderr).isZero()
            CompilationOutput.publish(temporary, output)
            assertThat(output).isRegularFile()
            assertThat(Files.readString(output)).contains("Ui_Form")
        }
    }

    @Test
    fun `invalid UI from installed compiler preserves existing output and reports error`() {
        val input = Files.writeString(root.resolve("broken.ui"), "<ui>invalid XML")
        val executable = System.getenv("QT_UI_COMPILER_UIC")
        val output = CompilationOutput.resolve(input, "", root, executable)
        Files.writeString(output, "previous output")
        val temporary = Files.createTempFile(root, ".qt-ui-", ".tmp")
        CompilerProcessRunner().use { runner ->
            val result = runner.run {
                GeneralCommandLine(UicCommand.resolve(executable)).withParameters("-o", temporary.toString(), input.toString()).createProcess()
            }
            assertThat(result.exitCode).isNotZero()
            assertThat(result.stderr).isNotBlank()
            assertThat(Files.readString(output)).isEqualTo("previous output")
        }
        Files.deleteIfExists(temporary)
    }
}
