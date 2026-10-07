package com.presenterpal.connection

import io.ktor.server.config.ApplicationConfig

data class RateLimitPolicy(
    val windowMillis: Long,
    val sessionCreationsPerIp: Int,
    val pairingAttemptsPerIp: Int,
    val pairingAttemptsPerCode: Int,
    val websocketConnectionsPerIp: Int,
    val maxTrackedKeys: Int,
    val trustLoopbackProxy: Boolean,
) {
    init {
        require(windowMillis > 0)
        require(listOf(sessionCreationsPerIp, pairingAttemptsPerIp, pairingAttemptsPerCode,
            websocketConnectionsPerIp, maxTrackedKeys).all { it > 0 })
    }

    val retryAfterSeconds: Long get() = (windowMillis - 1) / 1_000 + 1
}

data class ConnectionConfig(
    val session: SessionPolicy,
    val rateLimits: RateLimitPolicy,
    val authenticationTimeoutMillis: Long,
    val pingIntervalMillis: Long,
    val pongTimeoutMillis: Long,
    val maxFrameBytes: Long,
    val httpMaxBodyBytes: Long,
    val cleanupIntervalMillis: Long,
) {
    init {
        require(listOf(authenticationTimeoutMillis, pingIntervalMillis, pongTimeoutMillis,
            maxFrameBytes, httpMaxBodyBytes, cleanupIntervalMillis).all { it > 0 })
    }

    companion object {
        // YAML is the source of defaults. Missing or invalid settings fail startup
        // instead of silently reverting to unrelated hardcoded values.
        fun from(applicationConfig: ApplicationConfig): ConnectionConfig {
            val config = applicationConfig.config("presenterpal.connection")
            fun positiveLong(path: String): Long {
                val value = config.property(path).getString().toLongOrNull()
                require(value != null && value > 0) { "presenterpal.connection.$path must be a positive integer" }
                return value
            }
            fun positiveInt(path: String): Int {
                val value = positiveLong(path)
                require(value <= Int.MAX_VALUE) { "presenterpal.connection.$path exceeds integer range" }
                return value.toInt()
            }
            fun millis(path: String): Long {
                val seconds = positiveLong(path)
                require(seconds <= Long.MAX_VALUE / 1_000) { "presenterpal.connection.$path is too large" }
                return seconds * 1_000
            }

            return ConnectionConfig(
                session = SessionPolicy(
                    codeLifetimeMillis = millis("session.codeLifetimeSeconds"),
                    requestLifetimeMillis = millis("session.requestLifetimeSeconds"),
                    reconnectGraceMillis = millis("session.reconnectGraceSeconds"),
                    sessionLifetimeMillis = millis("session.sessionLifetimeSeconds"),
                    maxSessions = positiveInt("session.maxSessions"),
                    maxPendingRequests = positiveInt("session.maxPendingRequests"),
                    maxDeviceLabelCharacters = positiveInt("session.maxDeviceLabelCharacters"),
                    outboundQueueCapacity = positiveInt("session.outboundQueueCapacity"),
                ),
                rateLimits = RateLimitPolicy(
                    windowMillis = millis("rateLimits.windowSeconds"),
                    sessionCreationsPerIp = positiveInt("rateLimits.sessionCreationsPerIp"),
                    pairingAttemptsPerIp = positiveInt("rateLimits.pairingAttemptsPerIp"),
                    pairingAttemptsPerCode = positiveInt("rateLimits.pairingAttemptsPerCode"),
                    websocketConnectionsPerIp = positiveInt("rateLimits.websocketConnectionsPerIp"),
                    maxTrackedKeys = positiveInt("rateLimits.maxTrackedKeys"),
                    // Optional for older local config files; proxy trust is opt-in.
                    trustLoopbackProxy = config.propertyOrNull("rateLimits.trustLoopbackProxy")?.getString()?.toBooleanStrict() ?: false,
                ),
                authenticationTimeoutMillis = millis("websocket.authenticationTimeoutSeconds"),
                pingIntervalMillis = millis("websocket.pingIntervalSeconds"),
                pongTimeoutMillis = millis("websocket.pongTimeoutSeconds"),
                maxFrameBytes = positiveLong("websocket.maxFrameBytes"),
                httpMaxBodyBytes = positiveLong("httpMaxBodyBytes"),
                cleanupIntervalMillis = positiveLong("cleanupIntervalMillis"),
            )
        }
    }
}
