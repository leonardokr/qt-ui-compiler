package com.ziondev.qtui.utils

import com.intellij.notification.NotificationType
import com.intellij.openapi.application.Application
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class NotificationHelperTest {
    private val application = mockk<Application>()
    private val project = mockk<Project>()
    private val pending = mutableListOf<Runnable>()
    private var disposed = false

    @BeforeEach
    fun setUp() {
        mockkStatic(ApplicationManager::class)
        every { ApplicationManager.getApplication() } returns application
        every { project.isDisposed } answers { disposed }
        every { application.invokeLater(any<Runnable>()) } answers {
            pending.add(firstArg())
            Unit
        }
    }

    @AfterEach
    fun tearDown() = unmockkStatic(ApplicationManager::class)

    @Test
    fun `disposed projects do not schedule notifications`() {
        disposed = true
        NotificationHelper.show(project, "finished", NotificationType.INFORMATION)
        assertThat(pending).isEmpty()
    }

    @Test
    fun `project disposal discards a notification already queued on the event thread`() {
        NotificationHelper.show(project, "finished", NotificationType.INFORMATION)
        assertThat(pending).hasSize(1)
        disposed = true
        // Accessing notification services on the mock application would fail.
        pending.single().run()
    }
}
