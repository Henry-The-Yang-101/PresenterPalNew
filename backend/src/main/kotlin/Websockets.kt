package com.presenterpal

import io.ktor.server.application.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import com.presenterpal.connection.ConnectionConfig
import kotlin.time.Duration.Companion.milliseconds

fun Application.configureWebsockets() {
    configureConnectionWebsockets(ConnectionConfig.from(environment.config))
}

fun Application.configureConnectionWebsockets(config: ConnectionConfig) {
    install(WebSockets) {
        pingPeriod = config.pingIntervalMillis.milliseconds
        timeout = config.pongTimeoutMillis.milliseconds
        maxFrameSize = config.maxFrameBytes
        masking = false
    }
}
