package com.presenterpal.app.widgets.laser.orientation

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.presenterpal.app.ui.GlassInk

/** Debug readout of the phone's direction while the laser is on. */
@Composable
fun OrientationReadout(enabled: Boolean, modifier: Modifier = Modifier) {
    val orientation by rememberOrientation(enabled)
    if (!enabled) return
    Text(
        orientation?.let { "Yaw ${formatDegrees(it.yaw)}   Pitch ${formatDegrees(it.pitch)}" } ?: "Waiting for motion sensor…",
        color = GlassInk,
        style = MaterialTheme.typography.bodySmall,
        modifier = modifier,
    )
}
