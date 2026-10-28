package com.presenterpal.app.widgets.laser.orientation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State

/**
 * Live phone orientation while [enabled]; null when off, before the first reading, or without a
 * motion sensor. Platform code owns the sensor and stops it as soon as this leaves the composition.
 */
@Composable
expect fun rememberOrientation(enabled: Boolean): State<Orientation?>
