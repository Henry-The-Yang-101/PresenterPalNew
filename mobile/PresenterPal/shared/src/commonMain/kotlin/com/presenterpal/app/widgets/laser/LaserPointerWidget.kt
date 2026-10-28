package com.presenterpal.app.widgets.laser

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import com.presenterpal.app.widgets.core.LocalPointerControls
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.WidgetSize
import com.presenterpal.app.widgets.laser.sizes.LaserFull
import com.presenterpal.app.widgets.laser.sizes.LaserHalf
import com.presenterpal.app.widgets.laser.sizes.LaserQuarter
import kotlinx.coroutines.delay

/** The desktop hides the dot after half a second of silence, so repeat well inside that. */
const val PointerRepeatMillis = 200L

object LaserPointerWidget : PresenterWidget {
    override val id = "laser-pointer"
    override val displayName = "Laser Pointer"

    // TODO: move into the shared session once the desktop connection exists.
    private val state = FlashlightState()

    @Composable
    override fun Content(size: WidgetSize, modifier: Modifier) {
        PointerBroadcast(state)
        when (size) {
            WidgetSize.FULL -> LaserFull(state, modifier)
            WidgetSize.HALF -> LaserHalf(state, modifier)
            WidgetSize.QUARTER -> LaserQuarter(state, modifier)
        }
    }
}

/** Keeps the dot on the desktop while the flashlight is on. Leaving the screen or switching it off stops the updates. */
@Composable
private fun PointerBroadcast(state: FlashlightState) {
    val pointer = LocalPointerControls.current
    val send by rememberUpdatedState(pointer.send)
    if (state.isOn && pointer.enabled) {
        LaunchedEffect(state.color) {
            while (true) {
                send(0.5f, 0.5f, state.color.color)
                delay(PointerRepeatMillis)
            }
        }
    }
}
