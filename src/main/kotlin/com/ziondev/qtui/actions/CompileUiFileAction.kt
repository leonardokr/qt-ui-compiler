package com.ziondev.qtui.actions

import com.ziondev.qtui.services.UiCompilerService
import com.ziondev.qtui.utils.NotificationHelper
import com.ziondev.qtui.utils.UiFileDetector
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.project.Project

class CompileUiFileAction : AnAction() {

    override fun getActionUpdateThread(): ActionUpdateThread {
        return ActionUpdateThread.BGT
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project: Project = e.project ?: return
        val selected = selectedFiles(e)
        val files = selected.filter { UiFileDetector.isUiFile(it, project) }
        when {
            files.size > 1 -> UiCompilerService.getInstance(project).compileUiFiles(files)
            files.size == 1 -> UiCompilerService.getInstance(project).compileUiFile(files.single())
            selected.isNotEmpty() -> NotificationHelper.notUiFile(project, selected.first().name)
        }
    }

    override fun update(e: AnActionEvent) {
        val project = e.project
        e.presentation.isEnabled = project != null && !project.isDisposed &&
            selectedFiles(e).any { UiFileDetector.isUiFile(it, project) }
        e.presentation.isVisible = true
    }

    private fun selectedFiles(e: AnActionEvent) =
        e.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY)?.takeIf { it.isNotEmpty() }?.toList()
            ?: listOfNotNull(e.getData(CommonDataKeys.VIRTUAL_FILE))
}
