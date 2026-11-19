package com.presenterpal.app.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
internal actual fun rememberSettingsDatabasePath(): String {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        val file = context.getDatabasePath("presenter-pal-settings.db")
        file.parentFile?.mkdirs()
        file.absolutePath
    }
}
