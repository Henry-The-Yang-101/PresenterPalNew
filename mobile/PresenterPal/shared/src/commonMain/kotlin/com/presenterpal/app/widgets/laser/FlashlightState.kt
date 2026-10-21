package com.presenterpal.app.widgets.laser

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.presenterpal.app.ui.AccentBlue
import com.presenterpal.app.ui.AccentGreen
import com.presenterpal.app.ui.AccentRed
import com.presenterpal.app.ui.AccentYellow

enum class FlashlightColor(val label: String, val color: Color) {
    RED("Red", AccentRed),
    YELLOW("Yellow", AccentYellow),
    GREEN("Green", AccentGreen),
    BLUE("Blue", AccentBlue),
}

/** What the laser widget remembers, shared by all of its sizes so switching size keeps the state. */
@Stable
class FlashlightState {
    var isOn by mutableStateOf(false)
    var color by mutableStateOf(FlashlightColor.RED)

    fun toggle() {
        isOn = !isOn
    }
}
