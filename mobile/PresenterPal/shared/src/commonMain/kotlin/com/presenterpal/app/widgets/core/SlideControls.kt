package com.presenterpal.app.widgets.core

import androidx.compose.runtime.staticCompositionLocalOf

/** Widgets rendered outside an approved presentation have inactive controls. */
data class SlideControls(
    val enabled: Boolean = false,
    val next: () -> Unit = {},
    val previous: () -> Unit = {},
)

val LocalSlideControls = staticCompositionLocalOf { SlideControls() }
