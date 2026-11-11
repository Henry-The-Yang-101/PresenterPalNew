package com.presenterpal.app.widgets.laser.pointer

import com.presenterpal.app.widgets.laser.orientation.Orientation
import com.presenterpal.app.widgets.laser.orientation.wrapDegrees

/** A place on the slide as fractions of its width and height, (0, 0) being the top-left corner. */
data class PointerPosition(val x: Float, val y: Float) {
    companion object {
        val Center = PointerPosition(0.5f, 0.5f)
    }
}

/**
 * How many degrees of turning carry the dot across the whole slide. The phone cannot tell how far
 * away the screen is, so this is a fixed guess; the shape is 16:9 so a degree moves the dot the same
 * distance sideways as up and down.
 */
data class AngularSpan(val yaw: Double, val pitch: Double) {
    companion object {
        val Default = AngularSpan(yaw = 40.0, pitch = 22.5)
    }
}

/**
 * Turns the phone's changing direction into a dot position. The first reading becomes the middle of
 * the slide; make a new tracker each time the laser comes on so every use starts from where the phone
 * points. [followRate] (0 to 1] is how much of the remaining distance the dot covers per reading:
 * 1 follows exactly, lower values hide hand tremor at the price of a little lag.
 */
class PointerTracker(
    private val span: AngularSpan = AngularSpan.Default,
    private val followRate: Double = 0.4,
) {
    private var anchor: Orientation? = null
    private var shownX = 0.5
    private var shownY = 0.5

    /** Center the pointer at the current aim and discard any remaining motion from the old anchor. */
    fun recenter(current: Orientation?) {
        anchor = current
        shownX = 0.5
        shownY = 0.5
    }

    fun position(current: Orientation): PointerPosition {
        val origin = anchor
        if (origin == null) {
            anchor = current
            return PointerPosition.Center
        }
        // Turning right raises yaw and tilting up raises pitch, but up on the slide is a smaller y.
        val x = (0.5 + wrapDegrees(current.yaw - origin.yaw) / span.yaw).coerceIn(0.0, 1.0)
        val y = (0.5 - (current.pitch - origin.pitch) / span.pitch).coerceIn(0.0, 1.0)
        shownX += followRate * (x - shownX)
        shownY += followRate * (y - shownY)
        return PointerPosition(shownX.toFloat(), shownY.toFloat())
    }
}
