package com.ziondev.qtui.settings

import com.intellij.openapi.application.Application
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import io.mockk.*
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class QtUiCompilerSettingsTest {
    @Test
    fun `service lookup uses each project container and imports application settings only once`() {
        val application = mockk<Application>()
        val legacy = LegacyQtUiCompilerSettings()
        legacy.loadState(QtUiCompilerSettings.State(uicPath = "legacy-uic"))
        val firstSettings = QtUiCompilerSettings()
        val secondSettings = QtUiCompilerSettings()
        val first = mockk<Project> {
            every { getService(QtUiCompilerSettings::class.java) } returns firstSettings
        }
        val second = mockk<Project> {
            every { getService(QtUiCompilerSettings::class.java) } returns secondSettings
        }
        mockkStatic(ApplicationManager::class)
        try {
            every { ApplicationManager.getApplication() } returns application
            every { application.getService(LegacyQtUiCompilerSettings::class.java) } returns legacy
            assertThat(QtUiCompilerSettings.getInstance(first)).isSameAs(firstSettings)
            firstSettings.state.uicPath = "first-uic"
            assertThat(QtUiCompilerSettings.getInstance(second)).isSameAs(secondSettings)
            assertThat(QtUiCompilerSettings.getInstance(first).state.uicPath).isEqualTo("first-uic")
            assertThat(secondSettings.state.uicPath).isEqualTo("legacy-uic")
            verify(exactly = 2) { application.getService(LegacyQtUiCompilerSettings::class.java) }
        } finally {
            unmockkStatic(ApplicationManager::class)
        }
    }

    @Test
    fun `projects import independent copies of legacy application preferences`() {
        val legacy = QtUiCompilerSettings.State(virtualEnvironmentPath = "legacy-venv", outputPath = "generated/")
        val first = QtUiCompilerSettings()
        val second = QtUiCompilerSettings()
        first.importApplicationSettings(legacy)
        second.importApplicationSettings(legacy)
        first.state.virtualEnvironmentPath = "first-project-venv"
        first.state.outputPath = "first-generated/"

        assertThat(second.state.virtualEnvironmentPath).isEqualTo("legacy-venv")
        assertThat(second.state.outputPath).isEqualTo("generated/")
        assertThat(legacy.virtualEnvironmentPath).isEqualTo("legacy-venv")
        assertThat(first.state.applicationSettingsImported).isTrue()
    }

    @Test
    fun `saved project preferences always take precedence over global preferences`() {
        val settings = QtUiCompilerSettings()
        settings.loadState(QtUiCompilerSettings.State(uicPath = "project-uic"))
        settings.importApplicationSettings(QtUiCompilerSettings.State(uicPath = "global-uic"))
        assertThat(settings.state.uicPath).isEqualTo("project-uic")
    }

    @Test
    fun `reset preferences do not import legacy values again after reload`() {
        val settings = QtUiCompilerSettings()
        settings.importApplicationSettings(QtUiCompilerSettings.State(virtualEnvironmentPath = "legacy"))
        settings.state.virtualEnvironmentPath = ".venv"
        val reloaded = QtUiCompilerSettings()
        reloaded.loadState(settings.state)
        reloaded.importApplicationSettings(QtUiCompilerSettings.State(virtualEnvironmentPath = "legacy"))
        assertThat(reloaded.state.virtualEnvironmentPath).isEqualTo(".venv")
    }
}
