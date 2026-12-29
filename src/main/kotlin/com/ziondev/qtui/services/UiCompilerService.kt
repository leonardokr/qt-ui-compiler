package com.ziondev.qtui.services

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.util.concurrency.AppExecutorUtil
import com.ziondev.qtui.QtUiCompilerBundle
import com.ziondev.qtui.settings.QtUiCompilerSettings
import com.ziondev.qtui.utils.NotificationHelper
import com.ziondev.qtui.utils.PathResolver
import com.ziondev.qtui.utils.PlatformUtils
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@Service(Service.Level.PROJECT)
class UiCompilerService(private val project: Project) : Disposable {
    private val logger = Logger.getInstance(UiCompilerService::class.java)
    private val disposed = AtomicBoolean(false)
    private val queue = CompilationQueue(AppExecutorUtil.createBoundedApplicationPoolExecutor("Qt UI Compiler", 1))
    private val runner = CompilerProcessRunner()
    private val cachedUicExecutable = AtomicReference<CachedExecutable?>(null)

    private data class CachedExecutable(val path: String, val settingsKey: List<String>)

    companion object {
        fun getInstance(project: Project): UiCompilerService = project.getService(UiCompilerService::class.java)
    }

    fun compileUiFile(uiFile: VirtualFile) {
        if (!isActive() || !uiFile.isValid || uiFile.isDirectory) return
        val settings = QtUiCompilerSettings.getInstance(project).state.copy()
        queue.submit(uiFile.path) { ticket -> executeCompilation(uiFile, settings, ticket) }
    }

    private fun executeCompilation(
        uiFile: VirtualFile,
        settings: QtUiCompilerSettings.State,
        ticket: CompilationQueue.Ticket
    ) {
        if (!isActive() || !uiFile.isValid) return
        val projectPath = project.basePath ?: return
        var temporary: Path? = null
        try {
            val executable = findUicExecutable(projectPath, settings)
            if (executable == null) {
                if (isCurrent(ticket)) NotificationHelper.uicNotFound(project, settings.virtualEnvironmentPath, settings.uicPath)
                return
            }
            val input = Paths.get(uiFile.path).toAbsolutePath().normalize()
            val output = CompilationOutput.resolve(input, settings.outputPath, Paths.get(projectPath), executable)
            if (output == input || (Files.exists(output) && Files.isSameFile(input, output))) {
                throw IOException(QtUiCompilerBundle.message("notification.error.output.sameAsInput"))
            }
            Files.createDirectories(output.parent)
            temporary = Files.createTempFile(output.parent, ".qt-ui-", ".${output.fileName.toString().substringAfterLast('.', "tmp")}")
            if (!isCurrent(ticket)) return

            val commandLine = buildCommandLine(executable, input, temporary, projectPath, settings)
            val result = runner.run { commandLine.createProcess() }
            if (!isCurrent(ticket)) return
            if (result.timedOut) {
                logger.warn("UIC process timed out for ${uiFile.path}")
                NotificationHelper.error(project, QtUiCompilerBundle.message("notification.error.timeout", 30))
            } else if (result.exitCode != 0) {
                val details = result.stderr.ifBlank { result.stdout }
                logger.warn("UIC failed (exit code ${result.exitCode}) for ${uiFile.path}; command: ${commandLine.commandLineString}; output: $details")
                NotificationHelper.compilationFailed(project, uiFile.name, result.exitCode, details)
            } else {
                val completedOutput = temporary
                if (ticket.publish { CompilationOutput.publish(completedOutput, output) } && isActive()) {
                    LocalFileSystem.getInstance().refreshNioFiles(listOf(output), true, false, null)
                    NotificationHelper.compilationSuccess(project, uiFile.name, output.fileName.toString())
                }
            }
        } catch (exception: ExecutionException) {
            invalidateCache()
            compilationError(uiFile, ticket, exception)
        } catch (exception: InvalidPathException) {
            compilationError(uiFile, ticket, exception)
        } catch (exception: IOException) {
            compilationError(uiFile, ticket, exception)
        } catch (exception: SecurityException) {
            compilationError(uiFile, ticket, exception)
        } catch (_: CancellationException) {
            // Superseded or disposed project work must not notify the user.
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            temporary?.let {
                try {
                    Files.deleteIfExists(it)
                } catch (exception: IOException) {
                    logger.warn("Cannot remove temporary UIC output: $it", exception)
                }
            }
        }
    }

    private fun compilationError(uiFile: VirtualFile, ticket: CompilationQueue.Ticket, exception: Exception) {
        logger.warn("Cannot compile UI file: ${uiFile.path}", exception)
        if (isCurrent(ticket)) {
            NotificationHelper.error(project, QtUiCompilerBundle.message(
                "notification.error.compilation.exception", uiFile.name, exception.message.orEmpty()
            ))
        }
    }

    private fun buildCommandLine(
        executable: String, input: Path, output: Path, projectPath: String, settings: QtUiCompilerSettings.State
    ): GeneralCommandLine {
        val commandLine = GeneralCommandLine(UicCommand.resolve(executable))
            .withParameters("-o", output.toString(), input.toString())
            .withWorkDirectory(projectPath)
        if (settings.virtualEnvironmentPath.isNotBlank()) {
            val venv = PathResolver.resolve(settings.virtualEnvironmentPath, projectPath, settings.useRelativePaths).toAbsolutePath()
            commandLine.withEnvironment("VIRTUAL_ENV", venv.toString())
            val currentPath = System.getenv(PlatformUtils.pathEnvVar).orEmpty()
            commandLine.withEnvironment(PlatformUtils.pathEnvVar, "${venv.resolve(PlatformUtils.scriptsDir)}${File.pathSeparator}$currentPath")
        }
        return commandLine
    }

    private fun findUicExecutable(projectPath: String, settings: QtUiCompilerSettings.State): String? {
        val key = listOf(settings.virtualEnvironmentPath, settings.uicPath, settings.useRelativePaths.toString(), projectPath)
        cachedUicExecutable.get()?.let { cached ->
            if (cached.settingsKey == key && isExecutable(cached.path)) return cached.path
        }
        val executable = resolveUicExecutable(projectPath, settings)
        cachedUicExecutable.set(executable?.let { CachedExecutable(it, key) })
        return executable
    }

    private fun resolveUicExecutable(projectPath: String, settings: QtUiCompilerSettings.State): String? {
        if (settings.uicPath.isNotBlank()) {
            val custom = PathResolver.resolve(settings.uicPath, projectPath, settings.useRelativePaths).toAbsolutePath().toString()
            if (isExecutable(custom)) return custom
        }
        if (settings.virtualEnvironmentPath.isNotBlank()) {
            val venv = PathResolver.resolve(settings.virtualEnvironmentPath, projectPath, settings.useRelativePaths).toAbsolutePath().toString()
            val candidates = PlatformUtils.getPyQt6Paths(venv) + PlatformUtils.getPySide6Paths(venv) +
                PlatformUtils.getPyQt5Paths(venv) + PlatformUtils.getPySide2Paths(venv)
            candidates.firstOrNull(::isExecutable)?.let { return it }
        }
        val directories = System.getenv(PlatformUtils.pathEnvVar).orEmpty().split(File.pathSeparator)
            .filter { it.isNotBlank() }.map { it.trim('"') }
        val extensions = if (PlatformUtils.isWindows) {
            listOf("") + (System.getenv("PATHEXT") ?: ".EXE;.CMD;.BAT;.COM").split(';').filter { it.isNotBlank() }
        } else listOf("")
        for (name in PlatformUtils.systemExecutables) {
            for (directory in directories) {
                for (extension in extensions) {
                    val candidate = Paths.get(directory, name + extension).toAbsolutePath().toString()
                    if (isExecutable(candidate)) return candidate
                }
            }
        }
        return null
    }

    private fun isExecutable(path: String): Boolean = File(path).let {
        it.isFile && (PlatformUtils.isWindows || it.canExecute())
    }

    private fun isActive(): Boolean = !disposed.get() && !project.isDisposed
    private fun isCurrent(ticket: CompilationQueue.Ticket): Boolean = isActive() && ticket.isCurrent()

    fun invalidateCache() { cachedUicExecutable.set(null) }

    override fun dispose() {
        disposed.set(true)
        queue.close()
        runner.close()
        invalidateCache()
    }
}
