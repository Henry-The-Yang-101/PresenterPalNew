package com.presenterpal.app.widgets.laser

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Crosshair
import com.composables.icons.lucide.Lucide
import com.presenterpal.app.settings.LocalSettings
import com.presenterpal.app.ui.AccentRed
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
import kotlinx.coroutines.flow.drop
import kotlin.time.TimeSource

/** The desktop hides the dot after half a second of silence, so repeat well inside that. */
const val PointerRepeatMillis = 200L

/** How often the phone's direction is checked; moved positions go out at about this rate. */
const val PointerPollMillis = 33L

object LaserPointerWidget : PresenterWidget {
    override val id = "laser-pointer"
    override val displayName = "Laser Pointer"
    override val icon = Lucide.Crosshair
    override val accent = AccentRed

    // TODO: move into the shared session once the desktop connection exists.
    private val state = FlashlightState()
    private var penOwner by mutableStateOf<Any?>(null)

    @Composable
    override fun Content(size: WidgetSize, modifier: Modifier) {
        val settings = LocalSettings.current
        val instance = remember { Any() }
        val initialLaser = remember(settings, instance) {
            settings.current.laser.also { saved ->
                state.applySettings(saved.color, saved.dotLevel)
                if (saved.penSelected && penOwner == null) penOwner = instance
            }
        }
        var penColor by remember(settings) { mutableStateOf(initialLaser.penColor) }
        LaunchedEffect(settings) {
            snapshotFlow { state.color }.drop(1).collect(settings::setLaserColor)
        }
        LaunchedEffect(settings) {
            snapshotFlow { state.level }.drop(1).collect(settings::setLaserDotLevel)
        }
        DisposableEffect(instance) {
            onDispose { if (penOwner === instance) penOwner = null }
        }
        val penSelected = penOwner === instance
        val thumbPosition by animateFloatAsState(if (penSelected) 1f else 0f, tween(160))
        val selectMode: (Boolean) -> Unit = { pen ->
            if (pen) penOwner = instance
            else if (penOwner === instance) penOwner = null
            settings.setPenSelected(pen)
        }
        if (penSelected) {
            PenWidget(
                modeSwitch = { PointerModeSwitch(true, thumbPosition, selectMode) },
                color = penColor,
                onColorChange = {
                    penColor = it
                    settings.setPenColor(it)
                },
                modifier = modifier,
            )
            return
        }
        val orientation = rememberOrientation(state.isOn)
        if (penOwner == null) PointerBroadcast(state, orientation)
        Column(modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 4.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                PointerModeSwitch(false, thumbPosition, selectMode)
                OrientationReadout(orientation, state.isOn, Modifier.padding(start = 12.dp))
            }
            val fill = Modifier.weight(1f).fillMaxWidth()
            when (size) {
                WidgetSize.FULL -> LaserFull(state, fill)
                WidgetSize.HALF -> LaserHalf(state, fill)
                WidgetSize.QUARTER -> LaserQuarter(state, fill)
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
    // A new tracker per use: it anchors on the first reading, and a colour or size change must not re-anchor it.
    val tracker = remember(state.isOn) { PointerTracker() }
    if (state.isOn && pointer.enabled) {
        LaunchedEffect(tracker) {
            val throttle = PointerThrottle(keepAliveMillis = PointerRepeatMillis)
            val clock = TimeSource.Monotonic.markNow()
            var shownColor = state.color
            var shownSize = state.dotSize
            while (true) {
                val position = orientation.value?.let(tracker::position) ?: PointerPosition.Center
                // Neither shows in the position, so resend at once rather than wait for the next repeat.
                if (state.color != shownColor || state.dotSize != shownSize) {
                    shownColor = state.color; shownSize = state.dotSize; throttle.reset()
                }
                if (throttle.shouldSend(position, clock.elapsedNow().inWholeMilliseconds)) {
                    send(position.x, position.y, shownColor.color, shownSize)
                }
                delay(PointerPollMillis)
            }
        }
    }
}
