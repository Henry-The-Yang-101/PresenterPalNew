package com.presenterpal.app.widgets.laser.orientation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreMotion.CMAttitudeReferenceFrameXArbitraryZVertical
import platform.CoreMotion.CMMotionManager
import platform.Foundation.NSOperationQueue

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun rememberOrientation(enabled: Boolean): State<Orientation?> {
    val orientation = remember { mutableStateOf<Orientation?>(null) }
    DisposableEffect(enabled) {
        orientation.value = null
        val manager = CMMotionManager()
        if (!enabled || !manager.deviceMotionAvailable) return@DisposableEffect onDispose {}
        manager.deviceMotionUpdateInterval = 1.0 / 60.0
        // Gravity-aligned and compass-free, like Android's game rotation vector.
        manager.startDeviceMotionUpdatesUsingReferenceFrame(
            CMAttitudeReferenceFrameXArbitraryZVertical, NSOperationQueue.mainQueue,
        ) { motion, _ ->
            // The matrix rotates the reference frame into the device frame, so the device's +Y axis
            // expressed in the reference frame (x east-ish, y north-ish, z up) is its second row.
            motion?.attitude?.rotationMatrix?.useContents { orientation.value = orientationOf(m21, m22, m23) }
        }
        onDispose { manager.stopDeviceMotionUpdates() }
    }
    return orientation
}
