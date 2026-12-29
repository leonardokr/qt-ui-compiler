package com.ziondev.qtui.utils

import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import com.intellij.testFramework.LightVirtualFile
import com.ziondev.qtui.settings.QtUiCompilerSettings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class UiFileDetectorTest {
    private val settings = QtUiCompilerSettings()
    private val project = mockk<Project>()

    @BeforeEach
    fun setUp() {
        mockkObject(QtUiCompilerSettings.Companion)
        mockkStatic("com.intellij.openapi.project.ProjectUtil")
        every { QtUiCompilerSettings.getInstance(project) } returns settings
        every { project.guessProjectDir() } returns null
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(QtUiCompilerSettings.Companion)
        unmockkStatic("com.intellij.openapi.project.ProjectUtil")
    }

    @Test
    fun `default filter accepts UI extension case insensitively`() {
        assertThat(UiFileDetector.isUiFile(LightVirtualFile("window.UI"), project)).isTrue()
        assertThat(UiFileDetector.isUiFile(LightVirtualFile("window.py"), project)).isFalse()
    }

    @Test
    fun `null and directories cannot be compiled`() {
        val directory = mockk<VirtualFile> { every { isDirectory } returns true }
        assertThat(UiFileDetector.isUiFile(null)).isFalse()
        assertThat(UiFileDetector.isUiFile(directory)).isFalse()
    }

    @Test
    fun `custom glob and regex filters restrict matching`() {
        settings.state.uiFilePattern = "dialog-*.ui"
        assertThat(UiFileDetector.isUiFile(LightVirtualFile("dialog-main.ui"), project)).isTrue()
        assertThat(UiFileDetector.isUiFile(LightVirtualFile("window.ui"), project)).isFalse()
        settings.state.uiFilePattern = "regex:dialog_[0-9]+\\.ui"
        assertThat(UiFileDetector.isUiFile(LightVirtualFile("dialog_42.ui"), project)).isTrue()
        assertThat(UiFileDetector.isUiFile(LightVirtualFile("dialog_main.ui"), project)).isFalse()
    }

    @Test
    fun `invalid persisted filters fall back to UI extension`() {
        settings.state.uiFilePattern = "regex:["
        assertThat(UiFileDetector.isUiFile(LightVirtualFile("window.ui"), project)).isTrue()
        assertThat(UiFileDetector.isUiFile(LightVirtualFile("window.py"), project)).isFalse()
    }
}
