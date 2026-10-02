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

// Only connection establishment messages are defined here. Presentation messages
// will get their own schema and dispatch path rather than unrestricted relaying.
@Serializable
data class ClientMessage(val v: Int, val type: String, val payload: ClientPayload? = null)

@Serializable
data class ClientPayload(val token: String)

@Serializable
data class ConnectionEvent(val type: String, val payload: EventPayload, val v: Int = 1)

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
)

class ConnectionFailure(val status: Int, val error: String, override val message: String) : RuntimeException(message)
