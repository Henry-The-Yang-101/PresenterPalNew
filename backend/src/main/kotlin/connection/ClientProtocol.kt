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
    GOTO("slide.goto", "slide.goto"),
}

sealed interface ClientCommand {
    data class Authenticate(val token: String) : ClientCommand
    data object Heartbeat : ClientCommand
    data class Navigate(val command: SlideCommand, val target: SlideTarget? = null) : ClientCommand
    data class Manifest(val value: PreviewManifest) : ClientCommand
    data class RequestPreviews(val value: PreviewRequest) : ClientCommand
    data class ReceivedPreview(val value: PreviewReceived) : ClientCommand
    data class PreviewsReady(val value: PreviewReady) : ClientCommand
    data class Preview(val value: PreviewPacket) : ClientCommand
    data class Present(val state: PresentationState) : ClientCommand
    data class Notes(val value: NotesUpdate) : ClientCommand
    data class Pointer(val value: PointerUpdate) : ClientCommand
    data class Caption(val value: CaptionUpdate) : ClientCommand
    data class Pen(val command: PenCommand, val value: PenInput) : ClientCommand
}

@Serializable
data class SlideTarget(val deckId: String, val slideId: String)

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
        "previews.manifest" -> ClientCommand.Manifest(payload<PreviewManifest>(message).validate())
        "previews.request" -> ClientCommand.RequestPreviews(payload<PreviewRequest>(message))
        "previews.received" -> ClientCommand.ReceivedPreview(payload<PreviewReceived>(message))
        "previews.ready" -> ClientCommand.PreviewsReady(payload<PreviewReady>(message))
        "notes.update" -> ClientCommand.Notes(payload<NotesUpdate>(message).validate())
        "pointer.update" -> ClientCommand.Pointer(payload<PointerUpdate>(message).validate())
        "caption.update" -> ClientCommand.Caption(payload<CaptionUpdate>(message).validate())
        "pen.update", "pen.stop", "pen.erase", "pen.undo" -> {
            val command = PenCommand.entries.first { it.wireType == message.type }
            ClientCommand.Pen(command, payload<PenInput>(message).validate(command))
        }
        "heartbeat" -> {
            if (message.payload != null) invalidMessage("Heartbeat must not contain a payload")
            ClientCommand.Heartbeat
        }
        else -> {
            val command = SlideCommand.entries.find { it.wireType == message.type || it.legacyType == message.type }
                ?: throw ConnectionFailure(400, "unsupported_message", "Message type is not supported")
            if (command == SlideCommand.GOTO) {
                val target = payload<SlideTarget>(message)
                if (!validPresentationId(target.deckId) || !validPresentationId(target.slideId)) invalidMessage("Invalid slide target")
                return ClientCommand.Navigate(command, target)
            }
            if (message.payload != null) invalidMessage("Slide commands must not contain a payload")
            ClientCommand.Navigate(command)
        }
    }
}

private fun invalidMessage(reason: String): Nothing = throw ConnectionFailure(400, "invalid_message", reason)

private inline fun <reified T> payload(message: Envelope): T = try {
    protocolJson.decodeFromJsonElement<T>(message.payload ?: invalidMessage("Missing payload"))
} catch (_: SerializationException) { invalidMessage("Invalid message payload") }
