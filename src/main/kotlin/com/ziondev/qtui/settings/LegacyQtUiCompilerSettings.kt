package com.ziondev.qtui.settings

import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage

/** Read existing application preferences once when initializing a project's settings. */
@State(name = "QtUiCompilerSettings", storages = [Storage("QtUiCompilerSettings.xml")])
class LegacyQtUiCompilerSettings : PersistentStateComponent<QtUiCompilerSettings.State> {
    private var legacyState = QtUiCompilerSettings.State()
    override fun getState(): QtUiCompilerSettings.State = legacyState
    override fun loadState(state: QtUiCompilerSettings.State) { legacyState = state }
}
