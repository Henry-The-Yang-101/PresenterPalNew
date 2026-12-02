package com.presenterpal.app.widgets.laser

import androidx.compose.runtime.getValue
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.runtime.setValue
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Crosshair
import com.composables.icons.lucide.Eraser
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Palette
import com.composables.icons.lucide.RotateCcw
import com.presenterpal.app.ui.*
import com.presenterpal.app.widgets.core.LocalPenControls
import com.presenterpal.app.widgets.core.LocalPointerControls
import com.presenterpal.app.widgets.core.WidgetSize
import com.presenterpal.app.widgets.laser.orientation.rememberOrientation
import com.presenterpal.app.widgets.laser.pointer.AngularSpan
import com.presenterpal.app.widgets.laser.pointer.PointerPosition
import com.presenterpal.app.widgets.laser.pointer.PointerThrottle
import com.presenterpal.app.widgets.laser.pointer.PointerTracker
import kotlinx.coroutines.delay
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

private val PenSpan = AngularSpan(yaw = 50.0, pitch = 30.0)

@Composable
internal fun PenWidget(
    size: WidgetSize,
    modeSwitch: @Composable () -> Unit,
    color: FlashlightColor,
    onColorChange: (FlashlightColor) -> Unit,
    modifier: Modifier = Modifier,
    unavailableLabel: String? = null,
    onStroke: () -> Unit = {},
) {
    val feedback = LocalPresenterFeedback.current
    val pen = LocalPenControls.current
    val target = pen.target
    val controls by rememberUpdatedState(pen)
    val penColor by rememberUpdatedState(if (target?.colorSupported == true) color else FlashlightColor.RED)
    val orientation = rememberOrientation(target != null)
    val tracker = remember(target?.instanceId) { PointerTracker(span = PenSpan) }
    val throttle = remember(target) { PointerThrottle(keepAliveMillis = PointerRepeatMillis) }
    var strokeId by remember(target) { mutableStateOf<String?>(null) }
    var pickerOpen by remember(target) { mutableStateOf(false) }
    // Like the laser: the full slot has room to keep the swatches out; smaller slots open them from a button.
    val colorSupported = target?.colorSupported == true
    val inlineColors = colorSupported && size == WidgetSize.FULL
    LaunchedEffect(inlineColors) { if (inlineColors) pickerOpen = false }
    PresenterBackHandler(pickerOpen) { feedback.haptic(); pickerOpen = false }
    fun reading() = orientation.value?.takeIf { it.yaw.isFinite() && it.pitch.isFinite() }

    if (target != null) {
        DisposableEffect(target) { onDispose { controls.stop(target) } }
        LaunchedEffect(target) {
            val clock = TimeSource.Monotonic.markNow()
            var sentStroke: String? = null
            var sentColor: FlashlightColor? = null
            // One sender, so a slow socket cannot build up coroutines of stale points.
            while (true) {
                val position = reading()?.let(tracker::position) ?: PointerPosition.Center
                val stroke = strokeId
                val colorToSend = penColor
                if (stroke != sentStroke || colorToSend != sentColor) throttle.reset()
                if (throttle.shouldSend(position, clock.elapsedNow().inWholeMilliseconds)) {
                    sentStroke = stroke
                    sentColor = colorToSend
                    controls.move(target, position.x.toDouble(), position.y.toDouble(), stroke, colorToSend.color)
                }
                delay(PointerPollMillis)
            }
        }
    }

    val pressToDraw = if (target == null || pickerOpen) Modifier else Modifier.pointerInput(target) {
        awaitEachGesture {
            awaitFirstDown().consume()
            val stroke = Uuid.random().toString()
            feedback.haptic()
            strokeId = stroke
            onStroke()
            try {
                waitForUpOrCancellation()?.consume()
            } finally {
                if (strokeId == stroke) strokeId = null
            }
        }
    }
    Column(modifier.fillMaxSize().padding(horizontal = 8.dp).padding(top = 4.dp, bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            modeSwitch()
            Row(Modifier.coachTarget("pen-tools"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RoundIconButton("Recalibrate", modifier = Modifier.coachTarget("pen-recenter"), enabled = target != null, cue = HapticCue.Success, onClick = {
                    strokeId = null
                    tracker.recenter(reading())
                    throttle.reset()
                    feedback.show("Pointer centered", ToastKind.Success, cue = null)
                }) { Icon(Lucide.Crosshair, null, Modifier.size(22.dp), tint = PresenterInk) }
                RoundIconButton("Erase all", enabled = target != null, cue = HapticCue.Warning, onClick = {
                    strokeId = null
                    target?.let(pen.erase)
                }) { Icon(Lucide.Eraser, null, Modifier.size(22.dp), tint = PresenterInk) }
                RoundIconButton("Undo", enabled = target != null, onClick = {
                    strokeId = null
                    target?.let(pen.undo)
                }) { Icon(Lucide.RotateCcw, null, Modifier.size(22.dp), tint = PresenterInk) }
                if (colorSupported && !inlineColors) {
                    RoundIconButton("Choose pen color", modifier = Modifier.coachTarget("pen-color"), onClick = {
                        strokeId = null
                        pickerOpen = !pickerOpen
                    }) { Icon(Lucide.Palette, null, Modifier.size(22.dp), tint = PresenterInk) }
                }
            }
        }
        val writing = strokeId != null
        val label = when {
            target == null && !LocalPointerControls.current.enabled -> LocalPointerControls.current.unavailableReason.replace("laser", "pen")
            target == null -> unavailableLabel ?: "Pen unavailable"
            writing -> "Drawing"
            else -> "Hold to draw"
        }
        Box(Modifier.weight(1f).fillMaxWidth().coachTarget("pen-pad")) {
            Column(
                Modifier.fillMaxSize()
                    .then(pressToDraw)
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        if (target == null) disabled()
                        else stateDescription = if (writing) "Drawing" else "Pen lifted"
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Pen(writing, target != null, penColor.color, Modifier.fillMaxHeight(0.78f))
                }
                Text(label, color = PresenterInk.copy(alpha = 0.7f))
            }
            androidx.compose.animation.AnimatedVisibility(pickerOpen,
                enter = fadeIn(tween(140)) + scaleIn(tween(180, easing = LinearOutSlowInEasing), initialScale = .95f, transformOrigin = TransformOrigin(1f, 0f)),
                exit = fadeOut(tween(100)) + scaleOut(tween(144), targetScale = .95f, transformOrigin = TransformOrigin(1f, 0f))) {
                ColorPickerOverlay(penColor, { onColorChange(it); pickerOpen = false }, { pickerOpen = false },
                    Modifier.fillMaxSize(), swatchDiameter = 48.dp, contentTopInset = 24.dp)
            }
        }
        if (inlineColors) {
            ColorSwatchRow(penColor, onColorChange,
                Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp, bottom = 8.dp).coachTarget("pen-color"))
        }
    }
}
