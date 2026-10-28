package com.presenterpal.app.widgets.laser

import com.presenterpal.app.widgets.laser.orientation.formatDegrees
import com.presenterpal.app.widgets.laser.orientation.orientationOf
import com.presenterpal.app.widgets.laser.orientation.wrapDegrees
import kotlin.test.Test
import kotlin.test.assertEquals

class OrientationTest {
    private val tolerance = 1e-9

    @Test
    fun `the top edge's direction gives heading and elevation`() {
        orientationOf(0.0, 1.0, 0.0).let { assertEquals(0.0, it.yaw, tolerance); assertEquals(0.0, it.pitch, tolerance) }
        assertEquals(90.0, orientationOf(1.0, 0.0, 0.0).yaw, tolerance)
        assertEquals(-90.0, orientationOf(-1.0, 0.0, 0.0).yaw, tolerance)
        assertEquals(180.0, orientationOf(0.0, -1.0, 0.0).yaw, tolerance)
        assertEquals(90.0, orientationOf(0.0, 0.0, 1.0).pitch, tolerance)
        assertEquals(-90.0, orientationOf(0.0, 0.0, -1.0).pitch, tolerance)
        assertEquals(45.0, orientationOf(0.0, 0.7071067811865476, 0.7071067811865476).pitch, 1e-6)
    }

    @Test
    fun `rounding noise just past straight up cannot produce NaN`() {
        assertEquals(90.0, orientationOf(0.0, 0.0, 1.0000001).pitch, tolerance)
        assertEquals(-90.0, orientationOf(0.0, 0.0, -1.0000001).pitch, tolerance)
    }

    @Test
    fun `wrapping folds any angle into minus 180 exclusive to 180 inclusive`() {
        assertEquals(-170.0, wrapDegrees(190.0), tolerance)
        assertEquals(170.0, wrapDegrees(-190.0), tolerance)
        assertEquals(0.0, wrapDegrees(720.0), tolerance)
        assertEquals(180.0, wrapDegrees(-180.0), tolerance)
        assertEquals(180.0, wrapDegrees(180.0), tolerance)
        assertEquals(10.0, wrapDegrees(-350.0), tolerance)
    }

    @Test
    fun `a turn across the back of the room is a small step`() {
        val before = orientationOf(0.0871557, -0.9961947, 0.0).yaw // 175 degrees
        val after = orientationOf(-0.0871557, -0.9961947, 0.0).yaw // -175 degrees: a 10 degree turn, not 350
        assertEquals(10.0, wrapDegrees(after - before), 1e-4)
    }

    @Test
    fun `degrees are shown with one decimal and no negative zero`() {
        assertEquals("12.3°", formatDegrees(12.34))
        assertEquals("-4.1°", formatDegrees(-4.06))
        assertEquals("0.0°", formatDegrees(-0.04))
        assertEquals("180.0°", formatDegrees(180.0))
        assertEquals("0.1°", formatDegrees(0.05))
    }
}
