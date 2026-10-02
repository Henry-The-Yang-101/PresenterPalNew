package com.presenterpal.connection

import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException

suspend fun DefaultWebSocketServerSession.rejectConnection(error: String, reason: String) {
    sendEvent(ConnectionEvent("connection.error", EventPayload(error = error, reason = reason)))
    close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, error))
}

suspend fun DefaultWebSocketServerSession.establishConnection(store: SessionStore, authenticationTimeoutMillis: Long) {
    val frame = withTimeoutOrNull(authenticationTimeoutMillis) { incoming.receiveCatching().getOrNull() }
    if (frame == null) {
        rejectConnection("authentication_timeout", "Authentication deadline exceeded (${authenticationTimeoutMillis} ms)")
        return
    }
    val authentication = decode(frame)
    if (authentication == null || authentication.v != 1 || authentication.type != "authenticate" ||
        authentication.payload?.token.isNullOrBlank() || authentication.payload.token.length > 128) {
        rejectConnection("invalid_authentication", "First message must be a v1 authenticate message with a credential")
        return
    }
    val connection = try { store.connect(authentication.payload.token) }
    catch (failure: ConnectionFailure) {
        rejectConnection(failure.error, failure.message)
        return
    }

    try {
        coroutineScope {
            val sender = launch {
                for (event in connection.events) sendEvent(event)
                close(CloseReason(CloseReason.Codes.NORMAL, "Connection ended"))
            }
            try {
                for (incomingFrame in incoming) {
                    val message = decode(incomingFrame)
                    if (message == null || message.v != 1) {
                        rejectConnection("invalid_message", "Expected a v1 JSON text message")
                        break
                    }
                    when {
                        message.type == "heartbeat" && message.payload == null ->
                            connection.emit("heartbeat.ack", EventPayload(sessionId = connection.sessionId))
                        else -> {
                            // Neither pending nor approved clients can relay arbitrary
                            // data. Presentation message schemas will be added later.
                            rejectConnection("unsupported_message", "Only heartbeat is supported after authentication")
                            break
                        }
                    }
                }
            } finally { sender.cancelAndJoin() }
        }
    } finally { store.disconnect(connection) }
}

private fun decode(frame: Frame): ClientMessage? {
    if (frame !is Frame.Text) return null
    return try { protocolJson.decodeFromString<ClientMessage>(frame.readText()) }
    catch (_: SerializationException) { null }
    catch (_: IllegalArgumentException) { null }
}

private suspend fun DefaultWebSocketServerSession.sendEvent(event: ConnectionEvent) {
    send(Frame.Text(protocolJson.encodeToString(event)))
}
