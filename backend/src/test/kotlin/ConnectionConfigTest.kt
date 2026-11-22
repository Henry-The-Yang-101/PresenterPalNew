package com.presenterpal

import com.presenterpal.connection.ConnectionConfig
import io.ktor.server.config.ApplicationConfigurationException
import io.ktor.server.config.MapApplicationConfig
import kotlin.test.*

class ConnectionConfigTest {
    @Test
    fun `missing configuration fails instead of substituting hardcoded defaults`() {
        assertFailsWith<ApplicationConfigurationException> { ConnectionConfig.from(MapApplicationConfig()) }
    }

    @Test
    fun `invalid limits and durations are rejected before startup`() {
        val invalid = listOf(
            "session.maxSessions" to "10001",
            "session.outboundQueueCapacity" to "0",
            "session.requestLifetimeSeconds" to "-1",
            "rateLimits.windowSeconds" to "0",
            "rateLimits.sessionCreationsPerIp" to "2147483648",
            "rateLimits.trustLoopbackProxy" to "not-a-boolean",
            "websocket.authenticationTimeoutSeconds" to "not-a-number",
            "websocket.pingIntervalSeconds" to Long.MAX_VALUE.toString(),
            "httpMaxBodyBytes" to "0",
        )
        invalid.forEach { (key, value) ->
            assertFailsWith<IllegalArgumentException>(key) { testConnectionConfig(mapOf(key to value)) }
        }
    }
}
