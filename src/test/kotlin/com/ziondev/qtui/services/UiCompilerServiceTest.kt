package com.ziondev.qtui.services

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.application.NonBlockingReadAction
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.util.concurrency.AppExecutorUtil
import com.ziondev.qtui.QtUiCompilerBundle
import com.ziondev.qtui.settings.QtUiCompilerSettings
import com.ziondev.qtui.utils.NotificationHelper
import com.ziondev.qtui.utils.PlatformUtils
import io.mockk.*
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class UiCompilerServiceTest {
    @TempDir lateinit var root: Path
    private val project = mockk<Project>(relaxed = true)
    private val settings = QtUiCompilerSettings()
    private val fileSystem = mockk<LocalFileSystem>(relaxed = true)
    private val indicator = mockk<ProgressIndicator>(relaxed = true)
    private val executor = Executors.newSingleThreadExecutor()
    private val commands = CopyOnWriteArrayList<GeneralCommandLine>()
    private lateinit var service: UiCompilerService

    @BeforeEach
    fun setUp() {
        mockkStatic(AppExecutorUtil::class, LocalFileSystem::class, ReadAction::class, ProjectFileIndex::class)
        mockkObject(QtUiCompilerSettings.Companion, QtUiCompilerBundle, NotificationHelper)
        mockkConstructor(CompilerProcessRunner::class, CompilationProgress::class)
        every { AppExecutorUtil.createBoundedApplicationPoolExecutor("Qt UI Compiler", 1) } returns executor
        every { LocalFileSystem.getInstance() } returns fileSystem
        every { QtUiCompilerSettings.getInstance(project) } returns settings
        every { project.basePath } returns root.toString()
        every { QtUiCompilerBundle.message(any(), *anyVararg()) } answers {
            firstArg<String>() + " " + arg<Array<Any>>(1).joinToString(" ")
        }
        every { NotificationHelper.error(any(), any()) } just Runs
        every { NotificationHelper.info(any(), any()) } just Runs
        every { NotificationHelper.show(any(), any(), any()) } just Runs
        every { NotificationHelper.uicNotFound(any(), any(), any()) } just Runs
        every { NotificationHelper.compilationSuccess(any(), any(), any()) } just Runs
        every { anyConstructed<CompilationProgress>().run(any(), any()) } answers {
            arg<(ProgressIndicator) -> Unit>(1).invoke(indicator)
        }
        every { anyConstructed<CompilerProcessRunner>().run(any<GeneralCommandLine>(), any()) } answers {
            val command = firstArg<GeneralCommandLine>()
            commands.add(command)
            Files.writeString(Path.of(command.parametersList.list[1]), "generated output")
            CompilerResult(0, "", "", false)
        }
        every { anyConstructed<CompilerProcessRunner>().close() } just Runs
        val scan = slot<Callable<List<VirtualFile>>>()
        val read = mockk<NonBlockingReadAction<List<VirtualFile>>>()
        every { ReadAction.nonBlocking<List<VirtualFile>>(capture(scan)) } returns read
        every { read.wrapProgress(indicator) } returns read
        every { read.expireWhen(any()) } returns read
        every { read.executeSynchronously() } answers { scan.captured.call() }
        every { ProjectFileIndex.getInstance(project) } returns mockk(relaxed = true)
        val tool = Files.writeString(root.resolve("compiler${PlatformUtils.executableExtension}"), "tool")
        check(tool.toFile().setExecutable(true))
        settings.state.uicPath = tool.toString()
        service = UiCompilerService(project)
    }

    @AfterEach
    fun tearDown() {
        if (::service.isInitialized) service.dispose()
        executor.shutdownNow()
        check(executor.awaitTermination(10, TimeUnit.SECONDS))
        unmockkConstructor(CompilerProcessRunner::class, CompilationProgress::class)
        unmockkObject(QtUiCompilerSettings.Companion, QtUiCompilerBundle, NotificationHelper)
        unmockkStatic(AppExecutorUtil::class, LocalFileSystem::class, ReadAction::class, ProjectFileIndex::class)
    }

    @Test
    fun `service constructs the command publishes output and refreshes VFS asynchronously`() {
        val input = file("window with spaces.ui")
        settings.state.virtualEnvironmentPath = "venv with spaces"
        settings.state.outputPath = "generated/Ui_\$1.py"
        service.compileUiFile(input)
        awaitQueue()

        val command = commands.single()
        assertThat(command.exePath).isEqualTo(settings.state.uicPath)
        assertThat(command.workDirectory).isEqualTo(root.toFile())
        assertThat(command.parametersList.list).hasSize(3)
        assertThat(command.parametersList.list[0]).isEqualTo("-o")
        assertThat(command.parametersList.list[2]).isEqualTo(Path.of(input.path).toString())
        assertThat(command.environment["VIRTUAL_ENV"]).isEqualTo(root.resolve("venv with spaces").toString())
        assertThat(command.environment[PlatformUtils.pathEnvVar]).startsWith(
            root.resolve("venv with spaces/${PlatformUtils.scriptsDir}").toString())
        val output = root.resolve("generated/Ui_window with spaces.py")
        assertThat(Files.readString(output)).isEqualTo("generated output")
        assertThat(Path.of(command.parametersList.list[1])).doesNotExist()
        verify { fileSystem.refreshNioFiles(listOf(output), true, false, null) }
        verify { NotificationHelper.compilationSuccess(project, "window with spaces.ui", output.fileName.toString()) }
    }

    @Test
    fun `failed compiler reports stderr cleans temporary file and preserves previous output`() {
        val input = file("window.ui")
        val output = Files.writeString(root.resolve("window.py"), "previous output")
        every { anyConstructed<CompilerProcessRunner>().run(any<GeneralCommandLine>(), any()) } answers {
            val command = firstArg<GeneralCommandLine>()
            commands.add(command)
            Files.writeString(Path.of(command.parametersList.list[1]), "partial output")
            CompilerResult(7, "", "Invalid UI XML at line 7", false)
        }
        service.compileUiFile(input)
        awaitQueue()
        assertThat(Files.readString(output)).isEqualTo("previous output")
        assertThat(Path.of(commands.single().parametersList.list[1])).doesNotExist()
        verify { NotificationHelper.error(project, match { it.contains("Invalid UI XML at line 7") }) }
        verify(exactly = 0) { fileSystem.refreshNioFiles(any(), any(), any(), any()) }
    }

    @Test
    fun `SDK launch failure is converted to an actionable notification`() {
        every { anyConstructed<CompilerProcessRunner>().run(any<GeneralCommandLine>(), any()) } throws ExecutionException("Cannot launch UIC")
        service.compileUiFile(file("window.ui"))
        awaitQueue()
        verify { NotificationHelper.error(project, match { it.contains("Cannot launch UIC") }) }
        assertNoTemporaryFiles()
    }

    @Test
    fun `output cannot overwrite the input UI file`() {
        val input = file("window.ui")
        settings.state.outputPath = "window.ui"
        service.compileUiFile(input)
        awaitQueue()
        assertThat(Files.readString(Path.of(input.path))).isEqualTo("source UI")
        verify { NotificationHelper.error(project, match { it.contains("sameAsInput") }) }
        assertThat(commands).isEmpty()
    }

    @Test
    fun `invalid output directory reports the preparation failure without launching UIC`() {
        Files.writeString(root.resolve("blocked"), "a file occupies the directory")
        settings.state.outputPath = "blocked/generated/"
        service.compileUiFile(file("window.ui"))
        awaitQueue()
        assertThat(commands).isEmpty()
        verify { NotificationHelper.error(project, match { it.contains("compilation.exception") }) }
        assertNoTemporaryFiles()
    }

    @Test
    fun `timeout preserves previous output and reports a timeout instead of compiler failure`() {
        val output = Files.writeString(root.resolve("window.py"), "previous output")
        every { anyConstructed<CompilerProcessRunner>().run(any<GeneralCommandLine>(), any()) } returns
            CompilerResult(-1, "", "", true)
        service.compileUiFile(file("window.ui"))
        awaitQueue()
        assertThat(Files.readString(output)).isEqualTo("previous output")
        verify { NotificationHelper.error(project, match { it.contains("notification.error.timeout") }) }
        verify(exactly = 0) { NotificationHelper.compilationSuccess(any(), any(), any()) }
        assertNoTemporaryFiles()
    }

    @Test
    fun `queued jobs retain the settings captured when requested`() {
        val release = CountDownLatch(1)
        executor.submit { check(release.await(10, TimeUnit.SECONDS)) }
        try {
            settings.state.outputPath = "original/"
            service.compileUiFile(file("window.ui"))
            settings.state.outputPath = "changed/"
        } finally {
            release.countDown()
        }
        awaitQueue()
        assertThat(root.resolve("original/window.py")).isRegularFile()
        assertThat(root.resolve("changed/window.py")).doesNotExist()
    }

    @Test
    fun `cancelled compiler preserves previous output and skips success notification`() {
        val output = Files.writeString(root.resolve("window.py"), "previous output")
        every { anyConstructed<CompilerProcessRunner>().run(any<GeneralCommandLine>(), any()) } returns
            CompilerResult(-1, "", "", false, cancelled = true)
        service.compileUiFile(file("window.ui"))
        awaitQueue()
        assertThat(Files.readString(output)).isEqualTo("previous output")
        verify(exactly = 0) { NotificationHelper.compilationSuccess(any(), any(), any()) }
        assertNoTemporaryFiles()
    }

    @Test
    fun `batch compiles each file and emits one summary`() {
        val first = file("first.ui")
        val second = file("second.ui")
        service.compileUiFiles(listOf(first, second))
        awaitQueue()
        assertThat(commands).hasSize(2)
        assertThat(root.resolve("first.py")).isRegularFile()
        assertThat(root.resolve("second.py")).isRegularFile()
        verify(exactly = 1) { NotificationHelper.show(project, match { it.contains("summary 2 0 0 2") }, any()) }
        verify(exactly = 0) { NotificationHelper.compilationSuccess(any(), any(), any()) }
    }

    @Test
    fun `batch rejects conflicting destinations before running a compiler`() {
        settings.state.outputPath = "shared.py"
        service.compileUiFiles(listOf(file("first.ui"), file("second.ui")))
        awaitQueue()
        assertThat(commands).isEmpty()
        assertThat(root.resolve("shared.py")).doesNotExist()
        verify { NotificationHelper.show(project, match { it.contains("summary 0 2 0 2") && it.contains("collision") }, any()) }
    }

    @Test
    fun `batch continues after a compiler failure and includes diagnostics in its summary`() {
        every { anyConstructed<CompilerProcessRunner>().run(any<GeneralCommandLine>(), any()) } answers {
            val command = firstArg<GeneralCommandLine>()
            commands.add(command)
            if (command.parametersList.list.last().endsWith("broken.ui")) {
                CompilerResult(7, "", "Invalid XML", false)
            } else {
                Files.writeString(Path.of(command.parametersList.list[1]), "generated output")
                CompilerResult(0, "", "", false)
            }
        }
        service.compileUiFiles(listOf(file("broken.ui"), file("valid.ui")))
        awaitQueue()
        assertThat(commands).hasSize(2)
        assertThat(root.resolve("broken.py")).doesNotExist()
        assertThat(root.resolve("valid.py")).isRegularFile()
        verify { NotificationHelper.show(project, match { it.contains("summary 1 1 0 2") && it.contains("Invalid XML") }, any()) }
        assertNoTemporaryFiles()
    }

    @Test
    fun `batch cancellation reaches the runner and skips remaining files`() {
        every { anyConstructed<CompilerProcessRunner>().run(any<GeneralCommandLine>(), any()) } answers {
            commands.add(firstArg())
            every { indicator.isCanceled } returns true
            assertThat(arg<() -> Boolean>(1).invoke()).isTrue()
            CompilerResult(-1, "", "", false, cancelled = true)
        }
        service.compileUiFiles(listOf(file("first.ui"), file("second.ui")))
        awaitQueue()
        assertThat(commands).hasSize(1)
        assertThat(root.resolve("first.py")).doesNotExist()
        assertThat(root.resolve("second.py")).doesNotExist()
        verify { NotificationHelper.show(project, match { it.contains("cancelled 0 0 2 2") }, any()) }
        assertNoTemporaryFiles()
    }

    @Test
    fun `closing a project before compiler completion prevents output publication`() {
        val output = Files.writeString(root.resolve("window.py"), "previous output")
        every { anyConstructed<CompilerProcessRunner>().run(any<GeneralCommandLine>(), any()) } answers {
            val command = firstArg<GeneralCommandLine>()
            Files.writeString(Path.of(command.parametersList.list[1]), "generated output")
            every { project.isDisposed } returns true
            assertThat(arg<() -> Boolean>(1).invoke()).isTrue()
            CompilerResult(0, "", "", false)
        }
        service.compileUiFile(file("window.ui"))
        awaitQueue()
        assertThat(Files.readString(output)).isEqualTo("previous output")
        verify(exactly = 0) { NotificationHelper.compilationSuccess(any(), any(), any()) }
        assertNoTemporaryFiles()
    }

    @Test
    fun `disposed projects reject new requests and close the process runner`() {
        every { project.isDisposed } returns true
        service.compileUiFile(file("window.ui"))
        service.compileUiFiles(emptyList())
        awaitQueue()
        assertThat(commands).isEmpty()
        verify(exactly = 0) { anyConstructed<CompilationProgress>().run(any(), any()) }
        service.dispose()
        verify { anyConstructed<CompilerProcessRunner>().close() }
    }

    private fun file(name: String): VirtualFile {
        val path = Files.writeString(root.resolve(name), "source UI")
        return mockk(relaxed = true) {
            every { this@mockk.name } returns name
            every { this@mockk.path } returns path.toString()
            every { extension } returns name.substringAfterLast('.')
            every { isValid } returns true
        }
    }

    private fun awaitQueue() { executor.submit {}.get(15, TimeUnit.SECONDS) }

    private fun assertNoTemporaryFiles() {
        Files.list(root).use { entries ->
            assertThat(entries.filter { it.fileName.toString().startsWith(".qt-ui-") }.toList()).isEmpty()
        }
    }
}
