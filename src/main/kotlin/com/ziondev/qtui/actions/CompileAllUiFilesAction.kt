package com.ziondev.qtui.actions

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.guessProjectDir
import com.ziondev.qtui.services.UiCompilerService

class CompileAllUiFilesAction : DumbAwareAction() {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project?.takeUnless { it.isDisposed } ?: return
        val selected = e.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY)?.toList()
            ?: listOfNotNull(e.getData(CommonDataKeys.VIRTUAL_FILE))
        val roots = selected.filter { it.isDirectory }.ifEmpty { listOfNotNull(project.guessProjectDir()) }
        if (roots.isNotEmpty()) UiCompilerService.getInstance(project).compileUiFiles(roots)
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = e.project?.isDisposed == false
    }
}
