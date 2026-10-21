package com.presenterpal.app.widgets.laser.sizes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.dp
import com.presenterpal.app.widgets.laser.ColorPickerOverlay
import com.presenterpal.app.widgets.laser.Flashlight
import com.presenterpal.app.widgets.laser.FlashlightState
import com.presenterpal.app.widgets.laser.PaletteButton
import com.presenterpal.app.widgets.laser.flashlightToggle

/** Quarter slot: a sideways flashlight and a palette button; the picker is compact to fit the short slot. */
@Composable
fun LaserQuarter(state: FlashlightState, modifier: Modifier = Modifier) {
    var pickerOpen by remember { mutableStateOf(false) }
    val blur by animateDpAsState(if (pickerOpen) 14.dp else 0.dp)

    Box(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxSize().blur(blur).flashlightToggle(state).padding(start = 24.dp, end = 64.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Flashlight(
                state.isOn,
                state.color.color,
                horizontal = true,
                Modifier.fillMaxHeight(0.5f)
            )
        }

        AnimatedVisibility(!pickerOpen, Modifier.align(Alignment.TopEnd), enter = fadeIn(), exit = fadeOut()) {
            PaletteButton({ pickerOpen = true }, Modifier.padding(12.dp))
        }

        AnimatedVisibility(
            pickerOpen,
            enter = fadeIn() + scaleIn(initialScale = 0.9f, transformOrigin = TransformOrigin(1f, 0f)),
            exit = fadeOut() + scaleOut(targetScale = 0.9f, transformOrigin = TransformOrigin(1f, 0f)),
        ) {
            ColorPickerOverlay(
                state.color, { state.color = it }, { pickerOpen = false },
                Modifier.fillMaxSize(),
                swatchDiameter = 48.dp,
                contentTopInset = 24.dp,
            )
        }
    }
}
