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
import kotlin.math.roundToInt

enum class FlashlightColor(val label: String, val color: Color) {
    RED("Red", AccentRed),
    YELLOW("Yellow", AccentYellow),
    GREEN("Green", AccentGreen),
    BLUE("Blue", AccentBlue),
}

/** The dot's diameter on the desktop, in CSS pixels. The desktop and backend accept the same range. */
const val MinDotSize = 8
const val MaxDotSize = 64

/** Dot size as a 0..1 position between [MinDotSize] and [MaxDotSize]; about 22 px, the size before it was adjustable. */
const val DefaultDotLevel = 0.25f

/** What the laser widget remembers, shared by all of its sizes so switching size keeps the state. */
@Stable
class FlashlightState {
    var isOn by mutableStateOf(false)
    var color by mutableStateOf(FlashlightColor.RED)

    /** Dot size as a 0..1 position in the size range. Switching the laser on or off keeps it. */
    var level by mutableStateOf(DefaultDotLevel)
        private set

    val dotSize: Int get() = MinDotSize + (level * (MaxDotSize - MinDotSize)).roundToInt()

    fun updateLevel(value: Float) {
        level = value.coerceIn(0f, 1f)
    }

    fun applySettings(color: FlashlightColor, level: Float) {
        this.color = color
        updateLevel(level)
    }

    fun toggle() {
        isOn = !isOn
    }
}
