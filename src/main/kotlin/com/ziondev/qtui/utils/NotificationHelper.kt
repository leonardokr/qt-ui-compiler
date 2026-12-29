package com.ziondev.qtui.utils

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.project.Project
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.util.text.StringUtil
import com.intellij.util.concurrency.AppExecutorUtil
import com.ziondev.qtui.QtUiCompilerBundle
import java.util.concurrent.TimeUnit

/**
 * Helper object for displaying notifications in a consistent manner.
 * Centralizes notification logic to avoid code duplication.
 */
object NotificationHelper {

    private const val NOTIFICATION_GROUP_ID = "Qt UI Compiler"

    /** Default expiration time for notifications in milliseconds. */
    private const val NOTIFICATION_EXPIRE_MS = 3000L

    /**
     * Shows a notification with the given content and type.
     * The notification will automatically expire after the configured time.
     *
     * @param project The project context for the notification.
     * @param content The notification message content.
     * @param type The type of notification (INFO, WARNING, ERROR).
     */
    fun show(project: Project, content: String, type: NotificationType) {
        if (project.isDisposed) return
        ApplicationManager.getApplication().invokeLater {
            if (project.isDisposed) return@invokeLater
            val group = NotificationGroupManager.getInstance().getNotificationGroup(NOTIFICATION_GROUP_ID)
            val notification = group?.createNotification(
                QtUiCompilerBundle.message("notification.title"),
                StringUtil.escapeXmlEntities(content),
                type
            )
            notification?.notify(project)
            notification?.let {
                AppExecutorUtil.getAppScheduledExecutorService().schedule({
                    ApplicationManager.getApplication().invokeLater { it.expire() }
                }, NOTIFICATION_EXPIRE_MS, TimeUnit.MILLISECONDS)
            }
        }
    }

    /**
     * Shows an information notification.
     */
    fun info(project: Project, content: String) {
        show(project, content, NotificationType.INFORMATION)
    }

    /**
     * Shows a warning notification.
     */
    fun warning(project: Project, content: String) {
        show(project, content, NotificationType.WARNING)
    }

    /**
     * Shows an error notification.
     */
    fun error(project: Project, content: String) {
        show(project, content, NotificationType.ERROR)
    }

    /**
     * Shows a success notification for compiled files.
     */
    fun compilationSuccess(project: Project, inputFileName: String, outputFileName: String) {
        info(project, QtUiCompilerBundle.message("notification.success.compiled", inputFileName, outputFileName))
    }

    /**
     * Shows an error notification for failed compilation.
     */
    fun compilationFailed(project: Project, fileName: String, exitCode: Int, details: String = "") {
        val message = QtUiCompilerBundle.message("notification.error.compilation.failed", fileName, exitCode)
        error(project, if (details.isBlank()) message else "$message\n${details.takeLast(2_000)}")
    }

    /**
     * Shows an error notification when UIC executable is not found.
     */
    fun uicNotFound(project: Project, venvPath: String, uicPath: String) {
        error(project, QtUiCompilerBundle.message("notification.error.uic.not.found", venvPath, uicPath))
    }

    /**
     * Shows a warning notification when the file is not a UI file.
     */
    fun notUiFile(project: Project, fileName: String) {
        warning(project, QtUiCompilerBundle.message("notification.error.not.ui.file", fileName))
    }
}
