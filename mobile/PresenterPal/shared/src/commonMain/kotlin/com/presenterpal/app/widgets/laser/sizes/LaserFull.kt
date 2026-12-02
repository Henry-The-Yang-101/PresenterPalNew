package com.presenterpal.app.widgets.laser.sizes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.presenterpal.app.widgets.laser.ColorSwatchRow
import com.presenterpal.app.widgets.laser.Flashlight
import com.presenterpal.app.widgets.laser.FlashlightState
import com.presenterpal.app.widgets.laser.StatusLabel
import com.presenterpal.app.widgets.laser.coachTarget
import com.presenterpal.app.widgets.laser.flashlightToggle

/** Full slot: big flashlight with the colour swatches always visible underneath. Drag the flashlight to size the dot. */
@Composable
fun LaserFull(state: FlashlightState, modifier: Modifier = Modifier, enabled: Boolean = true, onToggle: () -> Unit = state::toggle) {
    var dragging by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.weight(1f).fillMaxWidth().flashlightToggle(state, enabled, onToggle),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Flashlight(
                state.isOn && enabled,
                state.color.color,
                state.level,
                horizontal = false,
                Modifier.fillMaxHeight(0.7f).coachTarget("laser-flashlight"),
                onLevelChange = state::updateLevel,
                onDraggingChange = { dragging = it },
            )
            Spacer(Modifier.height(12.dp))
            StatusLabel(state.isOn, state.level, dragging)
        }
        ColorSwatchRow(
            state.color,
            { state.color = it },
            Modifier.padding(top = 8.dp, bottom = 16.dp).coachTarget("laser-color")
        )
    }
}
