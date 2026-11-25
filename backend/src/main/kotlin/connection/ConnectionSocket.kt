package com.presenterpal.connection

import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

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
    val authentication = try { decode(frame) as? ClientCommand.Authenticate } catch (_: ConnectionFailure) { null }
    if (authentication == null) {
        rejectConnection("invalid_authentication", "First message must be a v1 authenticate message with a credential")
        return
    }
    val connection = try { store.connect(authentication.token) }
    catch (failure: ConnectionFailure) {
        rejectConnection(failure.error, failure.message)
        return
    }

    try {
        coroutineScope {
            val sender = launch {
                while (true) {
                    // Queued events win over perishable pointer and caption updates.
                    // Once `events` is closed and drained the connection is over, so remaining live updates are dropped.
                    val event = select<ConnectionEvent?> {
                        connection.events.onReceiveCatching { it.getOrNull() }
                        connection.pointer.onReceiveCatching { it.getOrNull() }
                        connection.captions.onReceiveCatching { it.getOrNull() }
                    } ?: break
                    try { sendEvent(event) }
                    finally { event.binary?.let(connection::previewSent) }
                }
                close(CloseReason(CloseReason.Codes.NORMAL, "Connection ended"))
            }
            try {
                for (incomingFrame in incoming) {
                    val message = try { decode(incomingFrame) }
                    catch (failure: ConnectionFailure) {
                        rejectConnection(failure.error, failure.message)
                        break
                    }
                    when (message) {
                        ClientCommand.Heartbeat ->
                            connection.emit("heartbeat.ack", EventPayload(sessionId = connection.sessionId))
                        is ClientCommand.Navigate -> try { store.relaySlide(connection, message.command, message.target) }
                        catch (failure: ConnectionFailure) {
                            if (failure.error in setOf("desktop_offline", "desktop_busy", "stale_slide")) {
                                // Temporary receiver failure does not revoke an approved
                                // phone. Commands are never replayed after reconnect.
                                connection.emit("command.error", EventPayload(sessionId = connection.sessionId,
                                    error = failure.error, reason = failure.message))
                            } else {
                                rejectConnection(failure.error, failure.message)
                                break
                            }
                        }
                        is ClientCommand.Caption -> try { store.relayCaption(connection, message.value) }
                        catch (failure: ConnectionFailure) {
                            rejectConnection(failure.error, failure.message)
                            break
                        }
                        is ClientCommand.Pointer -> try { store.relayPointer(connection, message.value) }
                        catch (failure: ConnectionFailure) {
                            rejectConnection(failure.error, failure.message)
                            break
                        }
                        is ClientCommand.Pen -> try { store.relayPen(connection, message.command, message.value) }
                        catch (failure: ConnectionFailure) {
                            if (failure.error == "stale_pen_target" || failure.error == "pen_unavailable") {
                                connection.emit("command.error", EventPayload(sessionId = connection.sessionId,
                                    error = failure.error, reason = failure.message))
                            } else {
                                rejectConnection(failure.error, failure.message)
                                break
                            }
                        }
                        is ClientCommand.Present -> try { store.publishPresentation(connection, message.state) }
                        catch (failure: ConnectionFailure) {
                            rejectConnection(failure.error, failure.message)
                            break
                        }
                        is ClientCommand.Notes -> try { store.publishNotes(connection, message.value) }
                        catch (failure: ConnectionFailure) {
                            rejectConnection(failure.error, failure.message)
                            break
                        }
                        is ClientCommand.Manifest, is ClientCommand.Preview, is ClientCommand.RequestPreviews,
                        is ClientCommand.ReceivedPreview, is ClientCommand.PreviewsReady -> try { store.syncPreviews(connection, message) }
                        catch (failure: ConnectionFailure) {
                            if (failure.error == "preview_peer_offline") connection.emit("previews.error", EventPayload(error = failure.error, reason = failure.message))
                            else { rejectConnection(failure.error, failure.message); break }
                        }
                        is ClientCommand.Authenticate -> {
                            rejectConnection("unsupported_message", "Socket is already authenticated")
                            break
                        }
                    }
                }
            } finally { sender.cancelAndJoin() }
        }
    } finally { store.disconnect(connection) }
}

private fun decode(frame: Frame): ClientCommand {
    if (frame is Frame.Binary) return ClientCommand.Preview(decodePreviewPacket(frame.data))
    if (frame !is Frame.Text) throw ConnectionFailure(400, "invalid_message", "Expected a JSON text frame")
    return decodeClientCommand(frame.readText())
}

private suspend fun DefaultWebSocketServerSession.sendEvent(event: ConnectionEvent) {
    if (event.binary != null) send(Frame.Binary(true, event.binary))
    else send(Frame.Text(protocolJson.encodeToString(event)))
}
