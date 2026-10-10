package com.presenterpal.connection

import kotlinx.serialization.SerializationException

// This is the application-level allowlist. Ktor supplies frames; only validated
// commands cross into dispatch and only typed slide commands cross into routing.
enum class SlideCommand(val wireType: String, val legacyType: String) {
    NEXT("slide.next", "slides.next"),
    PREV("slide.previous", "slides.prev"),
}

sealed interface ClientCommand {
    data class Authenticate(val token: String) : ClientCommand
    data object Heartbeat : ClientCommand
    data class Navigate(val command: SlideCommand) : ClientCommand
}

fun decodeClientCommand(text: String): ClientCommand {
    val message = try { protocolJson.decodeFromString<ClientMessage>(text) }
    catch (_: SerializationException) { invalidMessage("Expected a v1 JSON message with known fields") }
    catch (_: IllegalArgumentException) { invalidMessage("Expected a v1 JSON message with known fields") }
    if (message.v != 1) invalidMessage("Only protocol version 1 is supported")
    return when (message.type) {
        "authenticate" -> {
            val token = message.payload?.token
            if (token.isNullOrBlank() || token.length > 128) {
                throw ConnectionFailure(400, "invalid_authentication", "Authentication requires a credential")
            }
            ClientCommand.Authenticate(token)
        }
        "heartbeat" -> {
            if (message.payload != null) invalidMessage("Heartbeat must not contain a payload")
            ClientCommand.Heartbeat
        }
        else -> {
            val command = SlideCommand.entries.find { it.wireType == message.type || it.legacyType == message.type }
                ?: throw ConnectionFailure(400, "unsupported_message", "Message type is not supported")
            if (message.payload != null) invalidMessage("Slide commands must not contain a payload")
            ClientCommand.Navigate(command)
        }
    }
}

private fun invalidMessage(reason: String): Nothing = throw ConnectionFailure(400, "invalid_message", reason)
