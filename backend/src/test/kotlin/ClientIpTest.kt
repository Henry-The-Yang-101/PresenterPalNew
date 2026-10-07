package com.presenterpal

import com.presenterpal.connection.rateLimitClientIp
import com.presenterpal.connection.InMemorySessionStore
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlinx.coroutines.runBlocking
import java.net.HttpURLConnection
import java.net.URI
import kotlin.test.*

class ClientIpTest {
    @Test
    fun `real Netty sockets preserve separate proxy forwarded client budgets`() {
        val settings = testConnectionConfig(mapOf(
            "rateLimits.trustLoopbackProxy" to "true",
            "rateLimits.sessionCreationsPerIp" to "1",
        ))
        val server = embeddedServer(Netty, host = "127.0.0.1", port = 0) {
            configureConnectionWebsockets(settings)
            configureConnectionRoutes(InMemorySessionStore(settings.session), settings)
        }.start(wait = false)
        try {
            val port = runBlocking { server.engine.resolvedConnectors().single().port }
            fun create(ip: String): Int {
                val connection = URI("http://127.0.0.1:$port/v1/sessions").toURL().openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.setRequestProperty("X-Real-IP", ip)
                connection.connectTimeout = 3_000
                connection.readTimeout = 3_000
                return try { connection.responseCode } finally { connection.disconnect() }
            }
            assertEquals(201, create("198.18.0.1"))
            assertEquals(429, create("198.18.0.1"))
            assertEquals(201, create("198.18.0.2"))
        } finally {
            server.stop(gracePeriodMillis = 100, timeoutMillis = 1_000)
        }
    }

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
