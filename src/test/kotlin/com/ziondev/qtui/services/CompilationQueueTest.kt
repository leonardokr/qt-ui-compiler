package com.ziondev.qtui.services

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class CompilationQueueTest {
    @Test
    fun `superseded running work cannot publish and intermediate saves are skipped`() {
        val queue = CompilationQueue(Executors.newSingleThreadExecutor())
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val published = CopyOnWriteArrayList<String>()
        try {
            queue.submit("window.ui") { ticket ->
                started.countDown()
                release.await()
                ticket.publish { published.add("old") }
            }
            assertThat(started.await(10, TimeUnit.SECONDS)).isTrue()
            queue.submit("window.ui") { ticket -> ticket.publish { published.add("intermediate") } }
            queue.submit("window.ui") { ticket ->
                ticket.publish { published.add("latest") }
                finished.countDown()
            }
            release.countDown()
            assertThat(finished.await(10, TimeUnit.SECONDS)).isTrue()
            assertThat(published).containsExactly("latest")
        } finally {
            release.countDown()
            queue.close()
        }
    }

    @Test
    fun `closing the queue interrupts running work and discards pending work`() {
        val queue = CompilationQueue(Executors.newSingleThreadExecutor())
        val started = CountDownLatch(1)
        val interrupted = CountDownLatch(1)
        val published = CopyOnWriteArrayList<String>()
        try {
            queue.submit("first.ui") {
                started.countDown()
                try {
                    CountDownLatch(1).await()
                } catch (_: InterruptedException) {
                    interrupted.countDown()
                }
            }
            assertThat(started.await(10, TimeUnit.SECONDS)).isTrue()
            queue.submit("second.ui") { ticket -> ticket.publish { published.add("pending") } }
            queue.close()
            queue.submit("third.ui") { ticket -> ticket.publish { published.add("closed") } }
            assertThat(interrupted.await(10, TimeUnit.SECONDS)).isTrue()
            assertThat(published).isEmpty()
        } finally {
            queue.close()
        }
    }
}
