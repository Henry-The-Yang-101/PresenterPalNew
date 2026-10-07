package com.presenterpal

import com.presenterpal.connection.rateLimitClientIp
import kotlin.test.*

class ClientIpTest {
    @Test
    fun `direct clients cannot choose their rate limit identity`() {
        assertEquals("203.0.113.1", rateLimitClientIp("203.0.113.1", "198.51.100.1", true))
        assertEquals("127.0.0.1", rateLimitClientIp("127.0.0.1", "198.51.100.1", false))
    }

    @Test
    fun `trusted local proxy preserves separate client budgets`() {
        assertEquals("198.51.100.1", rateLimitClientIp("127.0.0.1", "198.51.100.1", true))
        assertEquals("198.51.100.2", rateLimitClientIp("127.0.0.1", "198.51.100.2", true))
        assertEquals("2001:db8:0:0:0:0:0:1", rateLimitClientIp("::1", "2001:db8::1", true))
    }

    @Test
    fun `malformed forwarded values fall back without resolving hostnames`() {
        listOf(null, "example.com", "1.2.3.999", "1.2.3.4, 5.6.7.8", "::gg", "1", "", "::1%lo").forEach {
            assertEquals("127.0.0.1", rateLimitClientIp("127.0.0.1", it, true))
        }
    }
}
