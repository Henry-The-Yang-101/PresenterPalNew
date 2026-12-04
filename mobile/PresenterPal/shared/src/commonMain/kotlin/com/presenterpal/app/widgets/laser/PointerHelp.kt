package com.presenterpal.app.widgets.laser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.presenterpal.app.ui.PanelShape
import com.presenterpal.app.ui.PresenterIconButton
import com.presenterpal.app.ui.PresenterInk
import com.presenterpal.app.ui.PresenterTextButton
import com.presenterpal.app.widgets.core.LocalPresentationInteraction
import com.presenterpal.app.widgets.core.WidgetSize

internal val LocalOpenPointerHelp = staticCompositionLocalOf<(WidgetSize) -> Unit> { {} }

@Composable
internal fun PointerHelpButton(size: WidgetSize, modifier: Modifier = Modifier) {
    val openHelp = LocalOpenPointerHelp.current
    PresenterIconButton(onClick = { openHelp(size) }, modifier = modifier, enabled = LocalPresentationInteraction.current) {
        Icon(Lucide.Info, "Laser and pen instructions", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun PointerHelpDialog(size: WidgetSize, penColorSupported: Boolean, onDismiss: () -> Unit) {
    val inlineColors = size == WidgetSize.FULL
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = PanelShape,
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = PresenterInk,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        title = { Text("Laser and pen") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Laser", style = MaterialTheme.typography.titleSmall, color = PresenterInk)
                Text("Aim your phone at the middle of the screen, then tap the flashlight to turn the laser on.")
                Text("Move your phone to move the dot. Drag along the flashlight to change the dot's size.")
                Text(if (inlineColors) "Pick a color for the dot from the swatches." else "Tap the palette to change the dot's color.")
                Text("Switch to Pen to draw on your slides.")
                Text("Pen", style = MaterialTheme.typography.titleSmall, color = PresenterInk)
                Text("Aim your phone at the screen, then press and hold the drawing area to draw. Let go to lift the pen.")
                Text("If the pen drifts, aim at the middle of the screen and tap the crosshair to recenter it.")
                Text("Undo removes your last stroke. Tap the trash can to clear all strokes on this slide.")
                if (penColorSupported) Text(if (inlineColors) "Pick a color for the pen from the swatches." else "Tap the palette to change the pen color.")
                Text("Switch back to Laser using the mode switch.")
            }
        },
        confirmButton = { PresenterTextButton(onClick = onDismiss) { Text("Got it") } },
    )
}
