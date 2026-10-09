package com.presenterpal.app.events

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

enum class VolumeEvent {
    UP, DOWN
}

object VolumeEventBus {
    private val _events = MutableSharedFlow<VolumeEvent>(extraBufferCapacity = 1)
    val events: SharedFlow<VolumeEvent> = _events

    fun sendEvent(event: VolumeEvent) {
        _events.tryEmit(event)
    }
}
