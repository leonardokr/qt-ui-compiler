package com.ziondev.qtui.settings

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.project.Project

@State(
    name = "QtUiCompilerProjectSettings",
    storages = [Storage("QtUiCompilerSettings.xml")]
)
class QtUiCompilerSettings : PersistentStateComponent<QtUiCompilerSettings.State> {
    
    data class State(
        var virtualEnvironmentPath: String = ".venv",
        var uicPath: String = "",
        var uiFilePattern: String = "",
        var outputPath: String = "",
        var autoCompileEnabled: Boolean = true,
        var useRelativePaths: Boolean = true,
        var applicationSettingsImported: Boolean = false
    )
    
    private var myState = State()
    
    override fun getState(): State = myState
    
    override fun loadState(state: State) {
        myState = state.copy(applicationSettingsImported = true)
    }

    @Synchronized
    internal fun importApplicationSettings(legacy: State) {
        if (!myState.applicationSettingsImported) {
            myState = legacy.copy(applicationSettingsImported = true)
        }
    }
    
    companion object {
        fun getInstance(project: Project): QtUiCompilerSettings {
            return project.getService(QtUiCompilerSettings::class.java).also { settings ->
                if (!settings.state.applicationSettingsImported) {
                    val legacy = ApplicationManager.getApplication().getService(LegacyQtUiCompilerSettings::class.java)
                    settings.importApplicationSettings(legacy.state)
                }
            }
        }
    }
}
