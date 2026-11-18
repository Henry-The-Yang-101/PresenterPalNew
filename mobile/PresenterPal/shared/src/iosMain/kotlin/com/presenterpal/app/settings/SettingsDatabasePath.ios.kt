@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.presenterpal.app.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSUserDomainMask

@Composable
internal actual fun rememberSettingsDatabasePath(): String = remember {
    val dir = NSFileManager.defaultManager.URLForDirectory(
        directory = NSApplicationSupportDirectory,
        inDomain = NSUserDomainMask,
        appropriateForURL = null,
        create = true,
        error = null,
    )
    dir?.URLByAppendingPathComponent("presenter-pal-settings.db")?.path
        ?: "${NSHomeDirectory()}/Documents/presenter-pal-settings.db"
}
