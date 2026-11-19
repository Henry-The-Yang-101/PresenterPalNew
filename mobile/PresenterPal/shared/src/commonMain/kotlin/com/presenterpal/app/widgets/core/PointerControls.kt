package com.presenterpal.app.widgets.core

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Lets a widget move the dot on the presenting desktop; inactive outside an approved, started slideshow. */
data class PointerControls(
    val enabled: Boolean = false,
    val unavailableReason: String = "Start slideshow to use laser",
    /** [x] and [y] are fractions of the slide, (0, 0) being its top-left corner; [size] is the dot's diameter in px. */
    val send: (x: Float, y: Float, color: Color, size: Int) -> Unit = { _, _, _, _ -> },
)

val LocalPointerControls = staticCompositionLocalOf { PointerControls() }
