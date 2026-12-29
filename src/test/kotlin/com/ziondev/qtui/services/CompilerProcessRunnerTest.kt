package com.ziondev.qtui.services

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class CompilerProcessRunnerTest {
    @TempDir lateinit var root: Path

    @Test
    fun `successful process output is published only after completion`() {
        val destination = Files.writeString(root.resolve("window.py"), "previous output")
        val temporary = root.resolve("temporary.py")
        CompilerProcessRunner().use { runner ->
            val result = runner.run { start("success", temporary.toString()) }
            assertThat(result.exitCode).isZero()
            assertThat(result.stdout).contains("compiled")
            assertThat(Files.readString(destination)).isEqualTo("previous output")
            CompilationOutput.publish(temporary, destination)
            assertThat(Files.readString(destination)).isEqualTo("generated output")
        }
    }

    @Test
    fun `failed compiler preserves existing output and captures stderr`() {
        val destination = Files.writeString(root.resolve("window.py"), "previous output")
        val temporary = root.resolve("temporary.py")
        CompilerProcessRunner().use { runner ->
            val result = runner.run { start("failure", temporary.toString()) }
            assertThat(result.exitCode).isEqualTo(7)
            assertThat(result.stderr).contains("Invalid UI XML at line 7")
            assertThat(Files.readString(destination)).isEqualTo("previous output")
            assertThat(Files.readString(temporary)).isEqualTo("partial output")
        }
    }

    @Test
    fun `large stdout and stderr cannot deadlock and retained output is bounded`() {
        CompilerProcessRunner().use { runner ->
            val result = runner.run { start("noisy") }
            assertThat(result.exitCode).isZero()
            assertThat(result.stdout.length).isLessThanOrEqualTo(8_192)
            assertThat(result.stderr.length).isLessThanOrEqualTo(8_192)
            assertThat(result.stderr).endsWith("END_OF_ERROR")
        }
    }

    @Test
    fun `timeout kills process and preserves previous output`() {
        val output = Files.writeString(root.resolve("window.py"), "previous output")
        val process = AtomicReference<Process>()
        CompilerProcessRunner(200).use { runner ->
            val result = runner.run { start("hang", root.resolve("ready").toString()).also(process::set) }
            assertThat(result.timedOut).isTrue()
            await { !process.get().isAlive }
            assertThat(Files.readString(output)).isEqualTo("previous output")
        }
    }

    @Test
    fun `closing runner terminates active compiler and its child`() {
        val marker = root.resolve("child.pid")
        val process = AtomicReference<Process>()
        val runner = CompilerProcessRunner()
        val result = CompletableFuture.supplyAsync {
            runner.run { start("tree", marker.toString()).also(process::set) }
        }
        try {
            await { Files.exists(marker) && Files.readString(marker).isNotBlank() }
            val childPid = Files.readString(marker).toLong()
            runner.close()
            result.get(10, TimeUnit.SECONDS)
            await { !process.get().isAlive && ProcessHandle.of(childPid).map { !it.isAlive }.orElse(true) }
        } finally {
            runner.close()
        }
    }

    @Test
    fun `SDK launch exceptions propagate to service error handling`() {
        CompilerProcessRunner().use { runner ->
            assertThatThrownBy {
                runner.run { GeneralCommandLine(root.resolve("missing-uic.exe").toString()).createProcess() }
            }.isInstanceOf(ExecutionException::class.java)
        }
    }

    @Test
    fun `cancellation before launch never starts the compiler`() {
        CompilerProcessRunner().use { runner ->
            assertThatThrownBy {
                runner.run(isCancelled = { true }) { error("Must not launch") }
            }.isInstanceOf(CancellationException::class.java)
        }
    }

    @Test
    fun `cancelling an active compilation kills the process without reporting a timeout`() {
        val marker = root.resolve("ready")
        val cancelled = AtomicBoolean(false)
        val process = AtomicReference<Process>()
        CompilerProcessRunner().use { runner ->
            val future = CompletableFuture.supplyAsync {
                runner.run(isCancelled = cancelled::get) { start("hang", marker.toString()).also(process::set) }
            }
            await { Files.exists(marker) }
            cancelled.set(true)
            val result = future.get(10, TimeUnit.SECONDS)
            assertThat(result.cancelled).isTrue()
            assertThat(result.timedOut).isFalse()
            await { !process.get().isAlive }
        }
    }

    private fun start(vararg arguments: String): Process {
        val java = Path.of(System.getProperty("java.home"), "bin", if (System.getProperty("os.name").lowercase().contains("win")) "java.exe" else "java")
        val resource = requireNotNull(FakeUic::class.java.getResource("FakeUic.class"))
        var classes = Path.of(resource.toURI())
        repeat(FakeUic::class.java.name.split('.').size) { classes = classes.parent }
        return ProcessBuilder(listOf(java.toString(), "-cp", classes.toString(), FakeUic::class.java.name) + arguments).start()
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Subprocess did not reach the expected state" }
            Thread.sleep(20)
        }
    }
}
