package com.ziondev.qtui.services

import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import io.mockk.*
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class CompilationProgressTest {
    private val project = mockk<Project>(relaxed = true)
    private val manager = mockk<ProgressManager>()
    private val indicator = mockk<ProgressIndicator>(relaxed = true)
    private val worker = Executors.newSingleThreadExecutor()

    @BeforeEach
    fun setUp() {
        mockkStatic(ProgressManager::class)
        every { ProgressManager.getInstance() } returns manager
    }

    @AfterEach
    fun tearDown() {
        worker.shutdownNow()
        unmockkStatic(ProgressManager::class)
    }

    @Test
    fun `serial queue waits until the visible cancellable task finishes`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        every { manager.run(any<Task>()) } answers {
            val task = firstArg<Task.Backgroundable>()
            assertThat(task.title).isEqualTo("Compile selected UI files")
            assertThat(task.isCancellable).isTrue()
            worker.submit { task.run(indicator) }
            Unit
        }
        val future = CompletableFuture.runAsync {
            CompilationProgress(project).run("Compile selected UI files") {
                entered.countDown()
                check(release.await(10, TimeUnit.SECONDS))
            }
        }
        try {
            assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue()
            assertThat(future.isDone).isFalse()
        } finally {
            release.countDown()
        }
        future.get(10, TimeUnit.SECONDS)
        verify(exactly = 1) { indicator.checkCanceled() }
    }

    @Test
    fun `a task cancelled before starting releases the serial queue`() {
        every { manager.run(any<Task>()) } answers {
            firstArg<Task.Backgroundable>().onFinished()
        }
        CompletableFuture.runAsync {
            CompilationProgress(project).run("Compile") { error("Must not run") }
        }.get(10, TimeUnit.SECONDS)
    }

    @Test
    fun `interrupting the queue cancels its active indicator`() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        every { manager.run(any<Task>()) } answers {
            val task = firstArg<Task.Backgroundable>()
            worker.submit { task.run(indicator) }
            Unit
        }
        val queueThread = Thread {
            CompilationProgress(project).run("Compile") {
                entered.countDown()
                release.await()
            }
        }
        queueThread.start()
        try {
            assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue()
            queueThread.interrupt()
            queueThread.join(5_000)
            assertThat(queueThread.isAlive).isFalse()
            verify(exactly = 1) { indicator.cancel() }
        } finally {
            release.countDown()
        }
    }
}
