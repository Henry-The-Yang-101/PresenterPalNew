package com.presenterpal.app.widgets.laser.pointer

import com.presenterpal.app.widgets.laser.orientation.Orientation
import kotlin.test.Test
import kotlin.test.assertEquals

class PointerTrackerTest {
    private val tolerance = 1e-5f
    private val start = Orientation(yaw = 30.0, pitch = 10.0)

    private fun exact() = PointerTracker(followRate = 1.0).also { it.position(start) }

    private fun assertAt(x: Float, y: Float, actual: PointerPosition) {
        assertEquals(x, actual.x, tolerance)
        assertEquals(y, actual.y, tolerance)
    }

    @Test
    fun `the first reading is the middle of the slide`() {
        assertAt(0.5f, 0.5f, PointerTracker().position(start))
        assertAt(0.5f, 0.5f, exact().position(start))
    }

    @Test
    fun `turning right moves the dot right and tilting up moves it up`() {
        val tracker = exact()
        assertAt(0.75f, 0.5f, tracker.position(Orientation(start.yaw + 10.0, start.pitch)))
        assertAt(0.25f, 0.5f, tracker.position(Orientation(start.yaw - 10.0, start.pitch)))
        assertAt(0.5f, 0.25f, tracker.position(Orientation(start.yaw, start.pitch + 5.625)))
        assertAt(0.5f, 0.75f, tracker.position(Orientation(start.yaw, start.pitch - 5.625)))
    }

    @Test
    fun `half the span in either direction reaches the edge and no further`() {
        val tracker = exact()
        assertAt(1f, 0.5f, tracker.position(Orientation(start.yaw + 20.0, start.pitch)))
        assertAt(1f, 0.5f, tracker.position(Orientation(start.yaw + 90.0, start.pitch)))
        assertAt(0f, 0.5f, tracker.position(Orientation(start.yaw - 90.0, start.pitch)))
        assertAt(0.5f, 0f, tracker.position(Orientation(start.yaw, start.pitch + 60.0)))
        assertAt(0.5f, 1f, tracker.position(Orientation(start.yaw, start.pitch - 60.0)))
    }

    @Test
    fun `turning across the back of the room is a small step not a jump`() {
        val tracker = PointerTracker(followRate = 1.0).also { it.position(Orientation(175.0, 0.0)) }
        assertAt(0.75f, 0.5f, tracker.position(Orientation(-175.0, 0.0)))
        assertAt(0.25f, 0.5f, tracker.position(Orientation(165.0, 0.0)))
    }

    @Test
    fun `smoothing covers part of the remaining distance per reading`() {
        val tracker = PointerTracker(followRate = 0.5).also { it.position(start) }
        val target = Orientation(start.yaw + 20.0, start.pitch) // Raw position 1.0.
        assertEquals(0.75f, tracker.position(target).x, tolerance)
        assertEquals(0.875f, tracker.position(target).x, tolerance)
        assertEquals(0.9375f, tracker.position(target).x, tolerance)
    }

    @Test
    fun `a new tracker re-anchors where the phone points now`() {
        val moved = Orientation(start.yaw + 15.0, start.pitch - 4.0)
        assertAt(0.5f, 0.5f, PointerTracker().position(moved))
    }

    @Test
    fun `recalibrating the pen clears smoothing and anchors the current aim`() {
        val tracker = PointerTracker(span = AngularSpan(yaw = 50.0, pitch = 30.0))
        tracker.position(start)
        val moved = Orientation(start.yaw + 25.0, start.pitch - 15.0)
        assertAt(0.7f, 0.7f, tracker.position(moved))
        tracker.recenter(moved)
        assertAt(0.5f, 0.5f, tracker.position(moved))
        assertAt(0.3f, 0.3f, tracker.position(start))
        tracker.recenter(null)
        assertAt(0.5f, 0.5f, tracker.position(start))
    }
}
