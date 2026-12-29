package com.ziondev.qtui.actions

import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.Presentation
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.LightVirtualFile
import com.ziondev.qtui.services.UiCompilerService
import com.ziondev.qtui.settings.QtUiCompilerSettings
import io.mockk.*
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class CompileUiActionsTest {
    private val project = mockk<Project>()
    private val compiler = mockk<UiCompilerService>(relaxed = true)
    private val event = mockk<AnActionEvent>()
    private val presentation = Presentation()
    private val root = mockk<VirtualFile>(relaxed = true)

    @BeforeEach
    fun setUp() {
        mockkObject(QtUiCompilerSettings.Companion, UiCompilerService.Companion)
        mockkStatic("com.intellij.openapi.project.ProjectUtil")
        every { QtUiCompilerSettings.getInstance(project) } returns QtUiCompilerSettings()
        every { UiCompilerService.getInstance(project) } returns compiler
        every { project.isDisposed } returns false
        every { project.guessProjectDir() } returns root
        every { event.project } returns project
        every { event.presentation } returns presentation
        every { event.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY) } returns null
        every { event.getData(CommonDataKeys.VIRTUAL_FILE) } returns null
        every { root.isDirectory } returns true
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(QtUiCompilerSettings.Companion, UiCompilerService.Companion)
        unmockkStatic("com.intellij.openapi.project.ProjectUtil")
    }

    @Test
    fun `manual action compiles every selected UI file and ignores other types`() {
        val first = LightVirtualFile("first.ui")
        val second = LightVirtualFile("second.ui")
        every { event.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY) } returns arrayOf(first, LightVirtualFile("readme.txt"), second)
        CompileUiFileAction().actionPerformed(event)
        verify(exactly = 1) { compiler.compileUiFiles(listOf(first, second)) }
        verify(exactly = 0) { compiler.compileUiFile(any()) }
    }

    @Test
    fun `single file and editor context retain manual compilation`() {
        val file = LightVirtualFile("window.ui")
        every { event.getData(CommonDataKeys.VIRTUAL_FILE) } returns file
        CompileUiFileAction().actionPerformed(event)
        verify(exactly = 1) { compiler.compileUiFile(file) }
    }

    @Test
    fun `compile all uses selected directories or the project root`() {
        val directory = mockk<VirtualFile> { every { isDirectory } returns true }
        every { event.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY) } returns arrayOf(directory)
        CompileAllUiFilesAction().actionPerformed(event)
        verify { compiler.compileUiFiles(listOf(directory)) }
        every { event.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY) } returns null
        CompileAllUiFilesAction().actionPerformed(event)
        verify { compiler.compileUiFiles(listOf(root)) }
    }

    @Test
    fun `actions are disabled without a project`() {
        every { event.project } returns null
        CompileUiFileAction().update(event)
        assertThat(presentation.isEnabled).isFalse()
        presentation.isEnabled = true
        CompileAllUiFilesAction().update(event)
        assertThat(presentation.isEnabled).isFalse()
        CompileAllUiFilesAction().actionPerformed(event)
        verify(exactly = 0) { compiler.compileUiFiles(any()) }
    }
}
