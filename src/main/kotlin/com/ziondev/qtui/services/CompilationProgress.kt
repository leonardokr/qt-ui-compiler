package com.ziondev.qtui.services

import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Keep the serial queue's ticket alive until the visible background task finishes. */
internal class CompilationProgress(private val project: Project) {
    fun run(title: String, action: (ProgressIndicator) -> Unit) {
        val finished = CountDownLatch(1)
        val canceled = AtomicBoolean(false)
        val active = AtomicReference<ProgressIndicator?>()
        ProgressManager.getInstance().run(object : Task.Backgroundable(project, title, true) {
            override fun run(indicator: ProgressIndicator) {
                active.set(indicator)
                try {
                    if (canceled.get() || project.isDisposed) indicator.cancel()
                    indicator.checkCanceled()
                    action(indicator)
                } finally {
                    finished.countDown()
                }
            }

            override fun onFinished() { finished.countDown() }
        })
        try {
            finished.await()
        } catch (_: InterruptedException) {
            canceled.set(true)
            active.get()?.cancel()
            Thread.currentThread().interrupt()
        }
    }
}
