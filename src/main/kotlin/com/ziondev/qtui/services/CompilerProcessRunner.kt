package com.ziondev.qtui.services

import com.intellij.execution.configurations.GeneralCommandLine
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal data class CompilerResult(
    val exitCode: Int, val stdout: String, val stderr: String, val timedOut: Boolean, val cancelled: Boolean = false
)

/** Owns the active process so project disposal can terminate it and its children. */
internal class CompilerProcessRunner(private val timeoutMillis: Long = 30_000) : AutoCloseable {
    private val lock = Any()
    private var closed = false
    private var active: Process? = null

    fun run(commandLine: GeneralCommandLine, isCancelled: () -> Boolean = { false }): CompilerResult =
        run(isCancelled) { commandLine.createProcess() }

    fun run(isCancelled: () -> Boolean = { false }, start: () -> Process): CompilerResult {
        if (isCancelled()) throw CancellationException()
        synchronized(lock) { if (closed) throw CancellationException() }
        val process = start()
        synchronized(lock) {
            if (closed) {
                terminate(process)
                throw CancellationException()
            }
            active = process
        }
        val stdout = OutputTail()
        val stderr = OutputTail()
        val readers = listOf(read(process.inputStream, stdout), read(process.errorStream, stderr))
        try {
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
            var finished = false
            var cancelled = false
            while (!finished) {
                if (isCancelled()) {
                    cancelled = true
                    break
                }
                val remaining = deadline - System.nanoTime()
                if (remaining <= 0) break
                finished = process.waitFor(minOf(remaining, TimeUnit.MILLISECONDS.toNanos(100)), TimeUnit.NANOSECONDS)
            }
            if (!finished) terminate(process)
            readers.forEach { it.join(1_000) }
            return CompilerResult(if (finished) process.exitValue() else -1, stdout.text(), stderr.text(), !finished && !cancelled, cancelled)
        } catch (exception: InterruptedException) {
            terminate(process)
            Thread.currentThread().interrupt()
            throw exception
        } finally {
            synchronized(lock) { if (active === process) active = null }
            process.inputStream.close()
            process.errorStream.close()
            process.outputStream.close()
        }
    }

    private fun read(stream: InputStream, tail: OutputTail): Thread = thread(
        name = "Qt UI Compiler output", isDaemon = true
    ) {
        try {
            stream.bufferedReader().use { reader ->
                val buffer = CharArray(1_024)
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    tail.append(buffer, count)
                }
            }
        } catch (_: IOException) {
            // Closing or terminating a process can close its output pipes.
        }
    }

    private fun terminate(process: Process) {
        process.descendants().use { descendants -> descendants.forEach { it.destroyForcibly() } }
        process.destroyForcibly()
    }

    override fun close() = synchronized(lock) {
        closed = true
        active?.let(::terminate)
        Unit
    }

    private class OutputTail {
        private val content = StringBuilder()

        @Synchronized
        fun append(buffer: CharArray, count: Int) {
            content.append(buffer, 0, count)
            if (content.length > 8_192) content.delete(0, content.length - 8_192)
        }

        @Synchronized
        fun text(): String = content.toString().trim()
    }
}
