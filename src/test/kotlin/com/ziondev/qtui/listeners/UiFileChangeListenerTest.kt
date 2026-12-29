package com.ziondev.qtui.listeners

import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileSystem
import com.intellij.openapi.vfs.newvfs.events.VFileContentChangeEvent
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.ziondev.qtui.services.UiCompilerService
import com.ziondev.qtui.settings.QtUiCompilerSettings
import io.mockk.*
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class UiFileChangeListenerTest {
    private val settings = QtUiCompilerSettings()
    private val project = mockk<Project>()
    private val compiler = mockk<UiCompilerService>(relaxed = true)
    private val root = mockk<VirtualFile>(relaxed = true)
    private val fileSystem = mockk<VirtualFileSystem>(relaxed = true)

    @BeforeEach
    fun setUp() {
        mockkObject(QtUiCompilerSettings.Companion, UiCompilerService.Companion)
        mockkStatic("com.intellij.openapi.project.ProjectUtil")
        every { QtUiCompilerSettings.getInstance(project) } returns settings
        every { UiCompilerService.getInstance(project) } returns compiler
        every { project.isDisposed } returns false
        every { project.guessProjectDir() } returns root
        every { root.parent } returns null
        every { root.fileSystem } returns fileSystem
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(QtUiCompilerSettings.Companion, UiCompilerService.Companion)
        unmockkStatic("com.intellij.openapi.project.ProjectUtil")
    }

    @Test
    fun `saving a project UI file triggers a single compilation per event batch`() {
        val file = file("window.ui", root)
        UiFileChangeListener(project).after(mutableListOf(change(file), change(file)))
        verify(exactly = 1) { compiler.compileUiFile(file) }
    }

    @Test
    fun `files outside the project and non UI files are ignored`() {
        val foreignRoot = mockk<VirtualFile> {
            every { parent } returns null
            every { this@mockk.fileSystem } returns this@UiFileChangeListenerTest.fileSystem
        }
        UiFileChangeListener(project).after(mutableListOf(change(file("window.ui", foreignRoot)), change(file("window.py", root))))
        verify(exactly = 0) { compiler.compileUiFile(any()) }
    }

    @Test
    fun `disabled auto compilation and disposed projects ignore saves`() {
        settings.state.autoCompileEnabled = false
        UiFileChangeListener(project).after(mutableListOf(change(file("window.ui", root))))
        settings.state.autoCompileEnabled = true
        every { project.isDisposed } returns true
        UiFileChangeListener(project).after(mutableListOf(change(file("window.ui", root))))
        verify(exactly = 0) { compiler.compileUiFile(any()) }
    }

    @Test
    fun `invalid files and unrelated events are ignored`() {
        val invalid = file("deleted.ui", root)
        every { invalid.isValid } returns false
        UiFileChangeListener(project).after(mutableListOf(change(invalid), mockk<VFileEvent>()))
        verify(exactly = 0) { compiler.compileUiFile(any()) }
    }

    private fun file(name: String, parent: VirtualFile): VirtualFile = mockk {
        every { this@mockk.name } returns name
        every { path } returns "/project/$name"
        every { extension } returns name.substringAfterLast('.')
        every { isDirectory } returns false
        every { isValid } returns true
        every { this@mockk.parent } returns parent
        every { this@mockk.fileSystem } returns this@UiFileChangeListenerTest.fileSystem
    }

    private fun change(file: VirtualFile): VFileContentChangeEvent = VFileContentChangeEvent(null, file, 1, 2)
}
