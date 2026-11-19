package com.presenterpal.app.widgets.laser

import androidx.compose.runtime.*

/** One active pointer per workspace, including when multiple pointer widgets are visible. */
@Stable
class PointerSession {
    var laserOwner by mutableStateOf<Any?>(null)
        private set
    var penOwner by mutableStateOf<Any?>(null)
        private set
    fun laser(owner: Any, enabled: Boolean) {
        if (enabled) { laserOwner = owner; penOwner = null }
        else if (laserOwner === owner) laserOwner = null
    }
    fun pen(owner: Any, enabled: Boolean) {
        if (enabled) { penOwner = owner; laserOwner = null }
        else if (penOwner === owner) penOwner = null
    }
    fun release(owner: Any) { laser(owner, false); pen(owner, false) }
}

val LocalPointerSession = staticCompositionLocalOf { PointerSession() }
