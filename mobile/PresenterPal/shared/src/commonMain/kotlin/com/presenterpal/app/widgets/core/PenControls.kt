package com.presenterpal.app.widgets.core

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.presenterpal.app.pairing.PenTarget

data class PenControls(
    val target: PenTarget? = null,
    val move: suspend (PenTarget, Double, Double, String?, Color) -> Unit = { _, _, _, _, _ -> },
    val erase: (PenTarget) -> Unit = {},
    val undo: (PenTarget) -> Unit = {},
    val stop: (PenTarget) -> Unit = {},
)

val LocalPenControls = staticCompositionLocalOf { PenControls() }
