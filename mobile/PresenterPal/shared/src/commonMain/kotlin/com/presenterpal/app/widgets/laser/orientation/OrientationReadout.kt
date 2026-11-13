package com.presenterpal.app.widgets.laser.orientation

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import com.presenterpal.app.ui.PresenterInk

/** Debug readout of the phone's direction while the laser is on. */
@Composable
fun OrientationReadout(orientation: State<Orientation?>, enabled: Boolean, modifier: Modifier = Modifier) {
    if (!enabled) return
    // Read here, not by the caller, so each sensor update redraws only this text.
    Text(
        orientation.value?.let { "Yaw ${formatDegrees(it.yaw)}   Pitch ${formatDegrees(it.pitch)}" } ?: "Waiting for motion sensor…",
        color = PresenterInk,
        style = MaterialTheme.typography.bodySmall,
        modifier = modifier,
    )
}
