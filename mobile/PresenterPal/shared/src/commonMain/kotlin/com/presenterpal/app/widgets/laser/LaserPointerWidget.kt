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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Crosshair
import com.composables.icons.lucide.Lucide
import com.presenterpal.app.settings.LocalSettings
import com.presenterpal.app.settings.Tutorial
import com.presenterpal.app.widgets.core.LocalPresentationInteraction
import com.presenterpal.app.ui.AccentRed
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

    @Composable
    override fun Content(size: WidgetSize, modifier: Modifier) {
        val session = LocalPointerSession.current
        val pointer = LocalPointerControls.current
        val feedback = LocalPresenterFeedback.current
        val settings = LocalSettings.current
        val instance = remember { Any() }
        val initialLaser = remember(settings) { settings.current.laser }
        val state = remember(settings) { FlashlightState().apply { applySettings(initialLaser.color, initialLaser.dotLevel) } }
        var penColor by remember(settings) { mutableStateOf(initialLaser.penColor) }
        var penSelected by remember(settings) { mutableStateOf(initialLaser.penSelected) }
        LaunchedEffect(settings, state) {
            snapshotFlow { state.color }.drop(1).collect(settings::setLaserColor)
        }
        LaunchedEffect(settings, state) {
            snapshotFlow { state.level }.drop(1).collect(settings::setLaserDotLevel)
        }
        DisposableEffect(instance) { onDispose { session.release(instance) } }
        LaunchedEffect(pointer.enabled, session.laserOwner) {
            if (!pointer.enabled || session.laserOwner !== instance) state.isOn = false
            if (!pointer.enabled) session.release(instance)
        }
        LaunchedEffect(penSelected, pointer.enabled) {
            if (penSelected && pointer.enabled) session.pen(instance, true)
        }
        // A tip only helps once the tool works, and never on top of another prompt such as the volume-button tip.
        val tipsReady = settings.loaded && pointer.enabled && LocalPresentationInteraction.current
        val penTarget = LocalPenControls.current.target.takeIf { session.penOwner === instance }
        val laserTips = tipsReady && !penSelected && Tutorial.LASER !in settings.current.seenTutorials
        val penTips = tipsReady && penSelected && penTarget != null && Tutorial.PEN !in settings.current.seenTutorials
        val thumbPosition by animateFloatAsState(if (penSelected) 1f else 0f, tween(160), label = "Pointer mode")
        val selectMode: (Boolean) -> Unit = { pen ->
            if (pen != penSelected || (pen && session.penOwner !== instance)) {
                feedback.haptic(HapticCue.Selection)
                // Leaving a mode mid-walkthrough ends it; it would otherwise restart from the top next time.
                if (laserTips) settings.markTutorialSeen(Tutorial.LASER)
                if (penTips) settings.markTutorialSeen(Tutorial.PEN)
                state.isOn = false
                session.release(instance)
                penSelected = pen
                settings.setPenSelected(pen)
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
                    var drew by remember { mutableStateOf(false) }
                    CoachMarkHost(
                        active = penTips,
                        steps = penTutorial(drew, penTarget?.colorSupported == true, size),
                        onFinish = { settings.markTutorialSeen(Tutorial.PEN) },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        CompositionLocalProvider(LocalPenControls provides pen.copy(target = penTarget)) {
                            PenWidget(size, modeSwitch = { PointerModeSwitch(true, thumbPosition, selectMode) },
                                color = penColor, onColorChange = { penColor = it; settings.setPenColor(it) }, modifier = Modifier.fillMaxSize(),
                                unavailableLabel = if (pointer.enabled && session.penOwner !== instance) "Tap Pen to use here" else null,
                                onStroke = { drew = true })
                        }
                    }
                } else CoachMarkHost(
                    active = laserTips,
                    steps = laserTutorial(state.isOn, size),
                    onFinish = { settings.markTutorialSeen(Tutorial.LASER) },
                    modifier = Modifier.fillMaxSize(),
                ) {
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

internal fun laserTutorial(laserOn: Boolean, size: WidgetSize) = listOf(
    CoachStep("Aim your phone at the middle of the screen, then tap the flashlight to turn the laser on.",
        target = "laser-flashlight", done = laserOn),
    CoachStep("Move your phone to move the dot. Drag along the flashlight to change the dot's size.",
        target = "laser-flashlight"),
    CoachStep(if (size == WidgetSize.FULL) "Pick a color for the dot here." else "Tap here to change the dot's color.",
        target = "laser-color"),
    CoachStep("Switch to Pen to draw on your slides.", target = "pointer-mode"),
)

internal fun penTutorial(drew: Boolean, colorSupported: Boolean, size: WidgetSize) = listOfNotNull(
    CoachStep("Aim your phone at the screen, then press and hold here to draw. Let go to lift the pen.",
        target = "pen-pad", done = drew),
    CoachStep("If the pen drifts, aim at the middle of the screen and tap here to recenter it.",
        target = "pen-recenter"),
    CoachStep("Undo removes your last stroke and the eraser clears them all.", target = "pen-tools"),
    if (!colorSupported) null
    else CoachStep(if (size == WidgetSize.FULL) "Pick a color for the pen here." else "Tap here to change the pen color.",
        target = "pen-color"),
    CoachStep("Switch back to Laser here.", target = "pointer-mode"),
)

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
