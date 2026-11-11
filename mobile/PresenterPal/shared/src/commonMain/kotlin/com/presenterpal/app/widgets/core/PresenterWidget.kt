package com.presenterpal.app.widgets.core

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * A feature that can be placed in a layout slot (laser pointer, speaker notes, ...).
 *
 * Shared contract: changes here affect every widget, so get the whole team's sign-off first.
 */
interface PresenterWidget {
    /** Stable identifier, used when saving layout configurations. */
    val id: String
    val displayName: String

    /** Shown beside the name in the widget picker. */
    val icon: ImageVector

    /** Tints the picker icon; pick one that reads on a dark background. */
    val accent: Color
    val supportedSizes: Set<WidgetSize> get() = WidgetSize.entries.toSet()

    /** Renders the widget inside a slot of the given [size]. The slot's frame is drawn by the caller. */
    @Composable
    fun Content(size: WidgetSize, modifier: Modifier)
}
