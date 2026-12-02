package com.presenterpal.app.widgets.laser.sizes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearOutSlowInEasing
import com.presenterpal.app.ui.PresenterBackHandler
import com.presenterpal.app.ui.LocalPresenterFeedback
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.dp
import com.presenterpal.app.widgets.laser.ColorPickerOverlay
import com.presenterpal.app.widgets.laser.Flashlight
import com.presenterpal.app.widgets.laser.FlashlightState
import com.presenterpal.app.widgets.laser.PaletteButton
import com.presenterpal.app.widgets.laser.StatusLabel
import com.presenterpal.app.widgets.laser.coachTarget
import com.presenterpal.app.widgets.laser.flashlightToggle

/** Half slot: flashlight (drag it to size the dot) plus a palette button that opens the colour picker over the widget. */
@Composable
fun LaserHalf(state: FlashlightState, modifier: Modifier = Modifier, enabled: Boolean = true, onToggle: () -> Unit = state::toggle) {
    var pickerOpen by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    val feedback = LocalPresenterFeedback.current
    PresenterBackHandler(pickerOpen) { feedback.haptic(); pickerOpen = false }
    LaunchedEffect(enabled) { if (!enabled) pickerOpen = false }

    Box(modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().flashlightToggle(state, enabled, onToggle).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Flashlight(
                state.isOn && enabled,
                state.color.color,
                state.level,
                horizontal = false,
                Modifier.fillMaxHeight(0.72f).coachTarget("laser-flashlight"),
                onLevelChange = state::updateLevel,
                onDraggingChange = { dragging = it },
            )
            Spacer(Modifier.height(8.dp))
            StatusLabel(state.isOn, state.level, dragging)
        }

        AnimatedVisibility(!pickerOpen, Modifier.align(Alignment.TopEnd), enter = fadeIn(), exit = fadeOut()) {
            PaletteButton({ pickerOpen = true }, Modifier.padding(12.dp).coachTarget("laser-color"))
        }

        AnimatedVisibility(
            pickerOpen,
            enter = fadeIn(tween(140)) + scaleIn(tween(180, easing = LinearOutSlowInEasing), initialScale = 0.95f, transformOrigin = TransformOrigin(1f, 0f)),
            exit = fadeOut(tween(100)) + scaleOut(tween(144), targetScale = 0.95f, transformOrigin = TransformOrigin(1f, 0f)),
        ) {
            ColorPickerOverlay(
                state.color,
                { state.color = it; pickerOpen = false },
                { pickerOpen = false },
                Modifier.fillMaxSize()
            )
        }
    }
}
