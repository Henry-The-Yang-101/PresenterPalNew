package com.presenterpal.app.widgets.laser

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.key
import androidx.compose.runtime.CompositionLocalProvider
import com.presenterpal.app.ui.*
import com.presenterpal.app.widgets.core.LocalPenControls
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.presenterpal.app.widgets.core.LocalPointerControls
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.WidgetSize
import com.presenterpal.app.widgets.laser.orientation.Orientation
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

    @Composable
    override fun Content(size: WidgetSize, modifier: Modifier) {
        val session = LocalPointerSession.current
        val pointer = LocalPointerControls.current
        val feedback = LocalPresenterFeedback.current
        val instance = remember { Any() }
        val state = remember { FlashlightState() }
        var penColor by remember { mutableStateOf(FlashlightColor.RED) }
        var penSelected by remember { mutableStateOf(false) }
        DisposableEffect(instance) { onDispose { session.release(instance) } }
        LaunchedEffect(pointer.enabled, session.laserOwner) {
            if (!pointer.enabled || session.laserOwner !== instance) state.isOn = false
            if (!pointer.enabled) session.release(instance)
        }
        LaunchedEffect(penSelected, pointer.enabled) {
            if (penSelected && pointer.enabled) session.pen(instance, true)
        }
        val thumbPosition by animateFloatAsState(if (penSelected) 1f else 0f, tween(160), label = "Pointer mode")
        val selectMode: (Boolean) -> Unit = { pen ->
            if (pen != penSelected || (pen && session.penOwner !== instance)) {
                feedback.haptic(HapticCue.Selection)
                state.isOn = false
                session.release(instance)
                penSelected = pen
                if (pen && pointer.enabled) session.pen(instance, true)
            }
        }
        val toggle = {
            state.toggle()
            session.laser(instance, state.isOn)
        }
        // The old mode is disposed before the new one starts; only its visual shell fades in.
        key(penSelected) {
            val alpha = remember { Animatable(0f) }
            LaunchedEffect(Unit) { alpha.animateTo(1f, tween(130)) }
            Box(modifier.graphicsLayer { this.alpha = alpha.value }) {
                if (penSelected) {
                    val pen = LocalPenControls.current
                    CompositionLocalProvider(LocalPenControls provides if (session.penOwner === instance) pen else pen.copy(target = null)) {
                        PenWidget(modeSwitch = { PointerModeSwitch(true, thumbPosition, selectMode) },
                            color = penColor, onColorChange = { penColor = it }, modifier = Modifier.fillMaxSize(),
                            unavailableLabel = if (pointer.enabled && session.penOwner !== instance) "Tap Pen to use here" else null)
                    }
                } else {
                    val orientation = rememberOrientation(state.isOn && pointer.enabled)
                    if (session.laserOwner === instance) PointerBroadcast(state, orientation)
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 4.dp, end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            PointerModeSwitch(false, thumbPosition, selectMode)
                            if (!pointer.enabled) Text(pointer.unavailableReason, Modifier.weight(1f).padding(start = 12.dp),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        val fill = Modifier.weight(1f).fillMaxWidth()
                        when (size) {
                            WidgetSize.FULL -> LaserFull(state, fill, pointer.enabled, toggle)
                            WidgetSize.HALF -> LaserHalf(state, fill, pointer.enabled, toggle)
                            WidgetSize.QUARTER -> LaserQuarter(state, fill, pointer.enabled, toggle)
                        }
                    }
                }
            }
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
