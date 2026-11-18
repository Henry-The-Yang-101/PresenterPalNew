package com.presenterpal.app.settings

import androidx.lifecycle.ViewModel

class SettingsViewModel(dbPath: String) : ViewModel() {
    val controller = SettingsController(SqliteSettingsStore(dbPath))
    override fun onCleared() {
        controller.close()
    }
}
