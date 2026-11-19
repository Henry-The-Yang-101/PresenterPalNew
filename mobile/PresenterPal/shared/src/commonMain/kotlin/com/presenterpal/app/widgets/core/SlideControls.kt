package com.presenterpal.app.widgets.core

import androidx.compose.runtime.staticCompositionLocalOf

/** Widgets rendered outside an approved presentation have inactive controls. */
data class SlideControls(
    val enabled: Boolean = false,
    val next: () -> Unit = {},
    val previous: () -> Unit = {},
    val jump: (deckId: String, slideId: String) -> Unit = { _, _ -> },
    val pendingSlideId: String? = null,
)

val LocalSlideControls = staticCompositionLocalOf { SlideControls() }

/** False while choosing/editing layouts or while a workspace modal owns input. */
val LocalPresentationInteraction = staticCompositionLocalOf { true }
