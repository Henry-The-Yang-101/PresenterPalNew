package com.presenterpal

import com.presenterpal.connection.ConnectionRateLimiter
import kotlin.test.*

class ConnectionRateLimiterTest {
    @Test
    fun `rate limits isolate keys and expire their windows`() {
        var time = 0L
        val limiter = ConnectionRateLimiter(testConnectionConfig().rateLimits) { time }
        assertTrue(limiter.allow("first", 2))
        assertTrue(limiter.allow("first", 2))
        assertFalse(limiter.allow("first", 2))
        assertTrue(limiter.allow("second", 2))
        time = 60_000
        limiter.sweep()
        assertTrue(limiter.allow("first", 2))
    }

    @Test
    fun `configured window and tracked key capacity are enforced`() {
        var time = 0L
        val policy = testConnectionConfig().rateLimits.copy(windowMillis = 7_000, maxTrackedKeys = 1)
        val limiter = ConnectionRateLimiter(policy) { time }
        assertTrue(limiter.allow("first", 1))
        assertFalse(limiter.allow("second", 1))
        time = 6_999
        assertFalse(limiter.allow("first", 1))
        time = 7_000
        assertTrue(limiter.allow("second", 1))
    }
}
