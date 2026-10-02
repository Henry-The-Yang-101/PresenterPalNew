package com.presenterpal

import com.presenterpal.connection.ConnectionRateLimiter
import kotlin.test.*

class ConnectionRateLimiterTest {
    @Test
    fun `rate limits isolate keys and expire their windows`() {
        var time = 0L
        val limiter = ConnectionRateLimiter { time }
        assertTrue(limiter.allow("first", 2))
        assertTrue(limiter.allow("first", 2))
        assertFalse(limiter.allow("first", 2))
        assertTrue(limiter.allow("second", 2))
        time = 60_000
        limiter.sweep()
        assertTrue(limiter.allow("first", 2))
    }
}
