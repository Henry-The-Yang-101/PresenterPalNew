package com.presenterpal.app.widgets.laser

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.presenterpal.app.widgets.core.LocalPointerControls
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.WidgetSize
import com.presenterpal.app.widgets.laser.orientation.Orientation
import com.presenterpal.app.widgets.laser.orientation.OrientationReadout
import com.presenterpal.app.widgets.laser.orientation.rememberOrientation
import com.presenterpal.app.widgets.laser.pointer.PointerPosition
import com.presenterpal.app.widgets.laser.pointer.PointerThrottle
import com.presenterpal.app.widgets.laser.pointer.PointerTracker
import com.presenterpal.app.widgets.laser.sizes.LaserFull
import com.presenterpal.app.widgets.laser.sizes.LaserHalf
import com.presenterpal.app.widgets.laser.sizes.LaserQuarter
import kotlinx.coroutines.delay
import kotlin.time.TimeSource

/** The desktop hides the dot after half a second of silence, so repeat well inside that. */
const val PointerRepeatMillis = 200L

/** How often the phone's direction is checked; moved positions go out at about this rate. */
const val PointerPollMillis = 33L

object LaserPointerWidget : PresenterWidget {
    override val id = "laser-pointer"
    override val displayName = "Laser Pointer"

    // TODO: move into the shared session once the desktop connection exists.
    private val state = FlashlightState()

    @Composable
    override fun Content(size: WidgetSize, modifier: Modifier) {
        val orientation = rememberOrientation(state.isOn)
        PointerBroadcast(state, orientation)
        Box(modifier) {
            val fill = Modifier.fillMaxSize()
            when (size) {
                WidgetSize.FULL -> LaserFull(state, fill)
                WidgetSize.HALF -> LaserHalf(state, fill)
                WidgetSize.QUARTER -> LaserQuarter(state, fill)
            }
            OrientationReadout(orientation, state.isOn, Modifier.align(Alignment.TopCenter).padding(top = 8.dp))
        }
    }
}

/**
 * Moves the dot on the desktop with the phone while the flashlight is on. Wherever the phone points when the
 * laser comes on is the middle of the slide. Leaving the screen or switching it off stops the updates.
 */
@Composable
private fun PointerBroadcast(state: FlashlightState, orientation: State<Orientation?>) {
    val pointer = LocalPointerControls.current
    val send by rememberUpdatedState(pointer.send)
    // A new tracker per use: it anchors on the first reading, and a colour change must not re-anchor it.
    val tracker = remember(state.isOn) { PointerTracker() }
    if (state.isOn && pointer.enabled) {
        LaunchedEffect(tracker) {
            val throttle = PointerThrottle(keepAliveMillis = PointerRepeatMillis)
            val clock = TimeSource.Monotonic.markNow()
            var shownColor = state.color
            while (true) {
                val position = orientation.value?.let(tracker::position) ?: PointerPosition.Center
                if (state.color != shownColor) { shownColor = state.color; throttle.reset() }
                if (throttle.shouldSend(position, clock.elapsedNow().inWholeMilliseconds)) {
                    send(position.x, position.y, shownColor.color)
                }
                delay(PointerPollMillis)
            }
        }
    }
}
