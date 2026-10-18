package com.presenterpal.app.events

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import com.presenterpal.app.widgets.core.SlideControls

/** Platform input, owned by the host and active only while slide controls are enabled. */
interface VolumeButtonSource {
    fun start(onUp: () -> Unit, onDown: () -> Unit)
    fun stop()
}

/** Android feeds actual KeyEvents; iOS supplies an audio-volume observer. */
class HardwareVolumeButtonSource : VolumeButtonSource {
    private var onUp: (() -> Unit)? = null
    private var onDown: (() -> Unit)? = null

    override fun start(onUp: () -> Unit, onDown: () -> Unit) {
        this.onUp = onUp
        this.onDown = onDown
    }

    override fun stop() {
        onUp = null
        onDown = null
    }

    fun press(event: VolumeEvent): Boolean {
        val callback = (if (event == VolumeEvent.UP) onUp else onDown) ?: return false
        callback()
        return true
    }
}

fun SlideControls.handleVolume(event: VolumeEvent) {
    if (!enabled) return
    when (event) {
        VolumeEvent.UP -> next()
        VolumeEvent.DOWN -> previous()
    }
    VolumeEventBus.sendEvent(event)
}

@Composable
fun BindVolumeButtons(source: VolumeButtonSource, controls: SlideControls) {
    val current = rememberUpdatedState(controls)
    DisposableEffect(source, controls.enabled) {
        if (controls.enabled) source.start(
            onUp = { current.value.handleVolume(VolumeEvent.UP) },
            onDown = { current.value.handleVolume(VolumeEvent.DOWN) },
        ) else source.stop()
        onDispose { source.stop() }
    }
}
