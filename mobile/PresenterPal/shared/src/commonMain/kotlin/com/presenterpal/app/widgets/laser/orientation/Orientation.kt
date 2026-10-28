package com.presenterpal.app.widgets.laser.orientation

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.roundToInt

/**
 * Where the top edge of the phone points, in degrees. Pitch is above (+) or below (-) the horizon.
 * Yaw is the heading with 0° along the sensor's own reference direction: neither platform source
 * uses the compass, so only differences between two yaws mean anything.
 */
data class Orientation(val yaw: Double, val pitch: Double)

/** [x] east, [y] north, [z] up: the world-frame direction of the phone's top edge, as the sensors report it. */
fun orientationOf(x: Double, y: Double, z: Double): Orientation =
    Orientation(atan2(x, y).toDegrees(), asin(z.coerceIn(-1.0, 1.0)).toDegrees())

/** Folds any angle into (-180, 180], so a turn across the back of the room is a small step, not a jump. */
fun wrapDegrees(angle: Double): Double {
    val folded = ((angle + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
    return if (folded == -180.0) 180.0 else folded
}

/** One decimal place with a degree sign; common Kotlin has no String.format. */
fun formatDegrees(value: Double): String {
    val tenths = (abs(value) * 10).roundToInt()
    val sign = if (value < 0 && tenths != 0) "-" else ""
    return "$sign${tenths / 10}.${tenths % 10}°"
}

private fun Double.toDegrees() = this * 180.0 / PI
