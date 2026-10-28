package com.presenterpal.app.widgets.laser.pointer

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PointerThrottleTest {
    private val here = PointerPosition(0.5f, 0.5f)
    private val moved = PointerPosition(0.6f, 0.5f)

    @Test
    fun `the first position always goes out`() {
        assertTrue(PointerThrottle().shouldSend(here, 0))
    }

    @Test
    fun `a still dot is repeated only as a keep-alive`() {
        val throttle = PointerThrottle()
        assertTrue(throttle.shouldSend(here, 0))
        assertFalse(throttle.shouldSend(here, 33))
        assertFalse(throttle.shouldSend(here, 166))
        assertTrue(throttle.shouldSend(here, 200))
        assertFalse(throttle.shouldSend(here, 233))
        assertTrue(throttle.shouldSend(here, 400))
    }

    @Test
    fun `a moved dot is sent but no faster than the minimum interval`() {
        val throttle = PointerThrottle()
        assertTrue(throttle.shouldSend(here, 0))
        assertFalse(throttle.shouldSend(moved, 10))
        assertTrue(throttle.shouldSend(moved, 33))
        assertFalse(throttle.shouldSend(PointerPosition(0.6005f, 0.5f), 66)) // Below the noise threshold.
        assertTrue(throttle.shouldSend(PointerPosition(0.5f, 0.52f), 99))
    }

    @Test
    fun `reset makes the next position go out at once`() {
        val throttle = PointerThrottle()
        assertTrue(throttle.shouldSend(here, 0))
        assertFalse(throttle.shouldSend(here, 33))
        throttle.reset()
        assertTrue(throttle.shouldSend(here, 34))
    }
}
