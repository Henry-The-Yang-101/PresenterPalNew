package com.presenterpal.app.widgets.laser.orientation

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun rememberOrientation(enabled: Boolean): State<Orientation?> {
    val context = LocalContext.current
    val orientation = remember { mutableStateOf<Orientation?>(null) }
    DisposableEffect(context, enabled) {
        orientation.value = null
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        // The game vector fuses gyro and accelerometer without the compass, so laptops and projectors can't bend it.
        val sensor = manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (!enabled || sensor == null) return@DisposableEffect onDispose {}
        val matrix = FloatArray(9)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                // Some devices report extra values, which older getRotationMatrixFromVector versions reject.
                SensorManager.getRotationMatrixFromVector(matrix, event.values.copyOf(minOf(event.values.size, 4)))
                // The phone's +Y axis (its top edge) in world coordinates is the matrix's second column.
                orientation.value = orientationOf(matrix[1].toDouble(), matrix[4].toDouble(), matrix[7].toDouble())
            }
            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
        }
        manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose { manager.unregisterListener(listener) }
    }
    return orientation
}
