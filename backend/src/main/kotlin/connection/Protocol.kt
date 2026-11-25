package com.presenterpal.connection

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val protocolJson = Json { explicitNulls = false; encodeDefaults = true }

@Serializable
data class CreateSessionResponse(
    val sessionId: String,
    val desktopToken: String,
    val code: String,
    val codeExpiresAt: Long,
    val sessionExpiresAt: Long,
)

@Serializable
data class PairingRequest(val code: String, val deviceLabel: String)

@Serializable
data class PairingResponse(
    val sessionId: String,
    val requestId: String,
    val phoneToken: String,
    val matchingPhrase: String,
    val expiresAt: Long,
)

@Serializable
data class PairingDecision(val approved: Boolean)

@Serializable
data class ErrorResponse(val error: String, val message: String)

// Strict wire envelope. ClientProtocol validates the allowlist and each type's
// payload before dispatch; slide commands do not carry tokens or routing fields.
@Serializable
data class ClientMessage(val v: Int, val type: String, val payload: ClientPayload? = null)

@Serializable
data class ClientPayload(val token: String)

@Serializable
data class ConnectionEvent(val type: String, val payload: EventPayload, val v: Int = 1, @kotlinx.serialization.Transient val binary: ByteArray? = null)

@Serializable
data class EventPayload(
    val sessionId: String? = null,
    val requestId: String? = null,
    val role: String? = null,
    val state: String? = null,
    val peerConnected: Boolean? = null,
    val deviceLabel: String? = null,
    val matchingPhrase: String? = null,
    val error: String? = null,
    val reason: String? = null,
    val capabilities: List<String>? = null,
    val instanceId: String? = null,
    val seq: Long? = null,
    val mode: String? = null,
    val deckId: String? = null,
    val slideId: String? = null,
    val slideNumber: Int? = null,
    val slideCount: Int? = null,
    val syncId: String? = null,
    val manifestHash: String? = null,
    val slides: List<PreviewEntry>? = null,
    val hashes: List<String>? = null,
    val contentHash: String? = null,
    val notes: List<SlideNotes>? = null,
    val x: Double? = null,
    val y: Double? = null,
    val color: String? = null,
    val size: Int? = null,
    val captionText: String? = null,
    val penSupported: Boolean? = null,
    val penColorSupported: Boolean? = null,
    val strokeId: String? = null,
)

class ConnectionFailure(val status: Int, val error: String, override val message: String) : RuntimeException(message)
