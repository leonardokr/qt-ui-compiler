package com.ziondev.qtui.services

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.notification.NotificationType
import com.intellij.openapi.progress.ProgressIndicator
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
import com.ziondev.qtui.utils.UiFileDetector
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
    private val progress = CompilationProgress(project)
    private val cachedUicExecutable = AtomicReference<CachedExecutable?>(null)

    private data class CachedExecutable(val path: String, val settingsKey: List<String>)

    companion object {
        fun getInstance(project: Project): UiCompilerService = project.getService(UiCompilerService::class.java)
    }

    fun compileUiFile(uiFile: VirtualFile) {
        if (!isActive() || !uiFile.isValid || uiFile.isDirectory) return
        val settings = QtUiCompilerSettings.getInstance(project).state.copy()
        queue.submit(uiFile.path) { ticket ->
            progress.run(QtUiCompilerBundle.message("progress.compiling", uiFile.name)) { indicator ->
                indicator.isIndeterminate = true
                executeCompilation(uiFile, settings, ticket, indicator = indicator)
            }
        }
    }

    fun compileUiFiles(roots: List<VirtualFile>) {
        if (!isActive()) return
        val settings = QtUiCompilerSettings.getInstance(project).state.copy()
        val scope = roots.distinctBy { it.path }.toList()
        queue.submit("batch:" + scope.joinToString("|") { it.path }) { ticket ->
            progress.run(QtUiCompilerBundle.message("progress.batch")) { indicator ->
                try {
                    executeBatch(scope, settings, ticket, indicator)
                } catch (_: CancellationException) {
                    // A newer request or project disposal superseded this batch.
                } catch (exception: IOException) {
                    batchError(ticket, exception)
                } catch (exception: InvalidPathException) {
                    batchError(ticket, exception)
                } catch (exception: SecurityException) {
                    batchError(ticket, exception)
                }
            }
        }
    }

    private fun batchError(ticket: CompilationQueue.Ticket, exception: Exception) {
        logger.warn("Cannot compile selected UI files", exception)
        if (isCurrent(ticket)) NotificationHelper.error(project,
            QtUiCompilerBundle.message("notification.batch.error", exception.message.orEmpty()))
    }

    private fun executeBatch(
        roots: List<VirtualFile>, settings: QtUiCompilerSettings.State, ticket: CompilationQueue.Ticket,
        indicator: ProgressIndicator
    ) {
        if (!isCurrent(ticket)) return
        val projectPath = project.basePath ?: return
        indicator.isIndeterminate = true
        indicator.text = QtUiCompilerBundle.message("progress.scanning")
        val venv = settings.virtualEnvironmentPath.takeIf { it.isNotBlank() }?.let {
            PathResolver.resolve(it, projectPath, settings.useRelativePaths).toAbsolutePath().normalize()
        }
        val files = ReadAction.compute<List<VirtualFile>, RuntimeException> {
            val index = ProjectFileIndex.getInstance(project)
            UiFileCollector.collect(roots,
                matches = { UiFileDetector.matches(it, settings.uiFilePattern, project) },
                excluded = {
                    index.isExcluded(it) || index.isUnderIgnored(it) ||
                        (venv != null && Paths.get(it.path).toAbsolutePath().normalize().startsWith(venv))
                },
                checkCanceled = {
                    indicator.checkCanceled()
                    if (!isCurrent(ticket)) throw CancellationException()
                }
            )
        }
        if (!isCurrent(ticket)) return
        if (files.isEmpty()) {
            NotificationHelper.info(project, QtUiCompilerBundle.message("notification.batch.empty"))
            return
        }
        val executable = findUicExecutable(projectPath, settings)
        if (executable == null) {
            NotificationHelper.uicNotFound(project, settings.virtualEnvironmentPath, settings.uicPath)
            return
        }
        val inputs = files.map { Paths.get(it.path).toAbsolutePath().normalize() }
        val outputs = inputs.map { CompilationOutput.resolve(it, settings.outputPath, Paths.get(projectPath), executable) }
        val conflicts = UiFileCollector.conflictingOutputs(inputs, outputs)
        val results = mutableListOf<UiCompilationResult>()
        indicator.isIndeterminate = false
        for ((index, file) in files.withIndex()) {
            if (!isCurrent(ticket) || indicator.isCanceled) break
            indicator.text = QtUiCompilerBundle.message("progress.compiling", file.name)
            indicator.fraction = index.toDouble() / files.size
            val result = if (outputs[index] in conflicts) {
                UiCompilationResult(CompilationStatus.FAILED, QtUiCompilerBundle.message("notification.batch.collision", file.name))
            } else executeCompilation(file, settings, ticket, notify = false, executableOverride = executable, indicator = indicator)
            results.add(result)
        }
        if (!isCurrent(ticket)) return
        repeat(files.size - results.size) { results.add(UiCompilationResult(CompilationStatus.SKIPPED)) }
        val summary = CompilationSummary.from(results)
        val key = if (indicator.isCanceled) "notification.batch.cancelled" else "notification.batch.summary"
        if (!indicator.isCanceled) indicator.fraction = 1.0
        val message = QtUiCompilerBundle.message(key, summary.succeeded, summary.failed, summary.skipped, files.size)
        val details = results.filter { it.status == CompilationStatus.FAILED }.take(3).joinToString("\n") { it.detail.take(500) }
        NotificationHelper.show(project, if (details.isBlank()) message else "$message\n$details",
            if (summary.failed > 0) NotificationType.WARNING else NotificationType.INFORMATION)
    }

    private fun executeCompilation(
        uiFile: VirtualFile,
        settings: QtUiCompilerSettings.State,
        ticket: CompilationQueue.Ticket,
        notify: Boolean = true,
        executableOverride: String? = null,
        indicator: ProgressIndicator? = null
    ): UiCompilationResult {
        if (!isCurrent(ticket) || indicator?.isCanceled == true || !uiFile.isValid) return UiCompilationResult(CompilationStatus.SKIPPED)
        val projectPath = project.basePath ?: return UiCompilationResult(CompilationStatus.SKIPPED)
        var temporary: Path? = null
        return try {
            val executable = executableOverride ?: findUicExecutable(projectPath, settings)
            if (executable == null) {
                val detail = QtUiCompilerBundle.message("notification.error.uic.not.found", settings.virtualEnvironmentPath, settings.uicPath)
                return failure(ticket, detail, notify)
            }
            val input = Paths.get(uiFile.path).toAbsolutePath().normalize()
            val output = CompilationOutput.resolve(input, settings.outputPath, Paths.get(projectPath), executable)
            if (output == input || (Files.exists(output) && Files.isSameFile(input, output))) {
                throw IOException(QtUiCompilerBundle.message("notification.error.output.sameAsInput"))
            }
            Files.createDirectories(output.parent)
            temporary = Files.createTempFile(output.parent, ".qt-ui-", ".${output.fileName.toString().substringAfterLast('.', "tmp")}")
            if (!isCurrent(ticket)) return UiCompilationResult(CompilationStatus.SKIPPED)

            val commandLine = buildCommandLine(executable, input, temporary, projectPath, settings)
            val result = runner.run(isCancelled = { !isCurrent(ticket) || indicator?.isCanceled == true }) { commandLine.createProcess() }
            if (!isCurrent(ticket) || result.cancelled || indicator?.isCanceled == true) return UiCompilationResult(CompilationStatus.SKIPPED)
            if (result.timedOut) {
                logger.warn("UIC process timed out for ${uiFile.path}")
                failure(ticket, QtUiCompilerBundle.message("notification.error.timeout", 30), notify)
            } else if (result.exitCode != 0) {
                val details = result.stderr.ifBlank { result.stdout }
                logger.warn("UIC failed (exit code ${result.exitCode}) for ${uiFile.path}; command: ${commandLine.commandLineString}; output: $details")
                val message = QtUiCompilerBundle.message("notification.error.compilation.failed", uiFile.name, result.exitCode)
                failure(ticket, if (details.isBlank()) message else "$message\n${details.takeLast(2_000)}", notify)
            } else {
                val completedOutput = temporary
                if (ticket.publish { CompilationOutput.publish(completedOutput, output) } && isActive()) {
                    LocalFileSystem.getInstance().refreshNioFiles(listOf(output), true, false, null)
                    if (notify) NotificationHelper.compilationSuccess(project, uiFile.name, output.fileName.toString())
                    UiCompilationResult(CompilationStatus.SUCCESS)
                } else UiCompilationResult(CompilationStatus.SKIPPED)
            }
        } catch (exception: ExecutionException) {
            invalidateCache()
            compilationError(uiFile, ticket, exception, notify)
        } catch (exception: InvalidPathException) {
            compilationError(uiFile, ticket, exception, notify)
        } catch (exception: IOException) {
            compilationError(uiFile, ticket, exception, notify)
        } catch (exception: SecurityException) {
            compilationError(uiFile, ticket, exception, notify)
        } catch (_: CancellationException) {
            UiCompilationResult(CompilationStatus.SKIPPED)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            UiCompilationResult(CompilationStatus.SKIPPED)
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

    private fun failure(ticket: CompilationQueue.Ticket, detail: String, notify: Boolean): UiCompilationResult {
        if (notify && isCurrent(ticket)) NotificationHelper.error(project, detail)
        return UiCompilationResult(CompilationStatus.FAILED, detail)
    }

    private fun compilationError(
        uiFile: VirtualFile, ticket: CompilationQueue.Ticket, exception: Exception, notify: Boolean
    ): UiCompilationResult {
        logger.warn("Cannot compile UI file: ${uiFile.path}", exception)
        return failure(ticket, QtUiCompilerBundle.message(
            "notification.error.compilation.exception", uiFile.name, exception.message.orEmpty()), notify)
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
