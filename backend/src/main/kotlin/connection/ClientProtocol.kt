package com.presenterpal.connection

import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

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
    data class Present(val state: PresentationState) : ClientCommand
}

@Serializable
private data class Envelope(val v: Int, val type: String, val payload: JsonObject? = null)

fun decodeClientCommand(text: String): ClientCommand {
    val message = try { protocolJson.decodeFromString<Envelope>(text) }
    catch (_: SerializationException) { invalidMessage("Expected a v1 JSON message with known fields") }
    catch (_: IllegalArgumentException) { invalidMessage("Expected a v1 JSON message with known fields") }
    if (message.v != 1) invalidMessage("Only protocol version 1 is supported")
    return when (message.type) {
        "authenticate" -> {
            val token = try { message.payload?.let { protocolJson.decodeFromJsonElement<ClientPayload>(it).token } }
            catch (_: SerializationException) { invalidMessage("Invalid authentication payload") }
            if (token.isNullOrBlank() || token.length > 128) {
                throw ConnectionFailure(400, "invalid_authentication", "Authentication requires a credential")
            }
            ClientCommand.Authenticate(token)
        }
        "presentation.state" -> {
            val state = try { protocolJson.decodeFromJsonElement<PresentationState>(message.payload ?: invalidMessage("Missing state")) }
            catch (_: SerializationException) { invalidMessage("Invalid presentation state") }
            ClientCommand.Present(state.validate())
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
