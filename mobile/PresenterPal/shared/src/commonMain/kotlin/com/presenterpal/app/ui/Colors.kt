package com.presenterpal.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

// Pointer/pen ink colors: these represent the selected drawing color, not app accents.
val AccentRed = Color(0xFFEA4D47)
val AccentYellow = Color(0xFFE8FF6A)
val AccentGreen = Color(0xFF92FF5A)
val AccentBlue = Color(0xFF4A4AFF)

// Neutral surface fill.
val Tertiary: Color
    @androidx.compose.runtime.Composable get() = androidx.compose.material3.MaterialTheme.colorScheme.outline

/** `#RRGGBB`, the form sent over the wire; opacity is not carried. */
fun Color.toHex(): String = "#" + (toArgb() and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()
