package com.presenterpal.app.pairing

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.*
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*
import io.ktor.websocket.*
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.cancel
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val BACKEND_URL = "https://presenter-pal.duckdns.org"
internal val pairingJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

@Serializable
data class PhoneCredential(
    val sessionId: String,
    val requestId: String,
    val phoneToken: String,
    val matchingPhrase: String,
    val expiresAt: Long,
    val approved: Boolean = false,
)

@Serializable
data class PhoneEvent(val type: String, val payload: PhoneEventPayload = PhoneEventPayload(), val v: Int = 1)

@Serializable
data class PhoneEventPayload(
    val sessionId: String? = null, val role: String? = null, val state: String? = null,
    val peerConnected: Boolean? = null, val error: String? = null, val reason: String? = null,
)

@Serializable
private data class PairingRequest(val code: String, val deviceLabel: String)
@Serializable
private data class Authentication(val payload: TokenPayload, val v: Int = 1, val type: String = "authenticate")
@Serializable
private data class TokenPayload(val token: String)

enum class PhoneSlideCommand(val wireType: String) {
    NEXT("slide.next"), PREVIOUS("slide.previous")
}

@Serializable
private data class SlideMessage(val type: String, val v: Int = 1)

interface CredentialStore {
    fun read(): String?
    fun write(value: String): Boolean
    fun clear(): Boolean
}

class PairingFailure(val displayMessage: String, val terminal: Boolean = false) : Exception(displayMessage)

interface PhoneSocket {
    suspend fun receive(): PhoneEvent?
    suspend fun heartbeat()
    suspend fun navigate(command: PhoneSlideCommand)
    suspend fun close()
}

interface PhoneBackend {
    suspend fun requestPairing(code: String, deviceLabel: String): PhoneCredential
    suspend fun connect(credential: PhoneCredential): PhoneSocket
    suspend fun end(credential: PhoneCredential)
    fun close()
}

class KtorPhoneBackend(private val baseUrl: String = BACKEND_URL) : PhoneBackend {
    private val client = HttpClient {
        install(WebSockets) { maxFrameSize = 65_536 }
        install(HttpTimeout) { requestTimeoutMillis = 15_000; connectTimeoutMillis = 15_000 }
    }

    override suspend fun requestPairing(code: String, deviceLabel: String): PhoneCredential {
        val response = client.post("$baseUrl/v1/pairing-requests") {
            contentType(ContentType.Application.Json)
            setBody(pairingJson.encodeToString(PairingRequest(code, deviceLabel)))
        }
        when (response.status.value) {
            202 -> Unit
            404 -> throw PairingFailure("That code is invalid or expired. Get a fresh code from the extension.")
            429 -> throw PairingFailure("Too many pairing attempts. Wait a minute and try again.")
            400 -> throw PairingFailure("The pairing request was invalid. Please try again.")
            else -> throw PairingFailure("Presenter Pal is unavailable. Please try again.")
        }
        return pairingJson.decodeFromString<PhoneCredential>(response.bodyAsText()).also {
            if (it.sessionId.isBlank() || it.phoneToken.isBlank() || it.requestId.isBlank() || it.matchingPhrase.isBlank()) {
                throw PairingFailure("Presenter Pal returned an invalid pairing response.")
            }
        }
    }

    override suspend fun connect(credential: PhoneCredential): PhoneSocket {
        val session = withTimeout(15_000) {
            client.webSocketSession(urlString = "${baseUrl.replace("https:", "wss:").replace("http:", "ws:")}/v1/ws")
        }
        try {
            session.send(Frame.Text(pairingJson.encodeToString(Authentication(TokenPayload(credential.phoneToken)))))
        } catch (error: Throwable) { session.cancel(); throw error }
        return object : PhoneSocket {
            override suspend fun receive(): PhoneEvent? {
                val frame = session.incoming.receiveCatching().getOrNull() ?: return null
                if (frame !is Frame.Text) throw PairingFailure("Unexpected server message. Pair again.", terminal = true)
                return pairingJson.decodeFromString<PhoneEvent>(frame.readText())
            }
            override suspend fun heartbeat() { session.send(Frame.Text("""{"v":1,"type":"heartbeat"}""")) }
            override suspend fun navigate(command: PhoneSlideCommand) {
                session.send(Frame.Text(pairingJson.encodeToString(SlideMessage(command.wireType))))
            }
            override suspend fun close() { session.close(); session.cancel() }
        }
    }

    override suspend fun end(credential: PhoneCredential) {
        val response = client.delete("$baseUrl/v1/sessions/${credential.sessionId.encodeURLPath()}") {
            bearerAuth(credential.phoneToken)
        }
        if (response.status.value !in listOf(204, 401, 404)) {
            throw PairingFailure("Could not end the session. Check your connection and try again.")
        }
    }

    override fun close() { client.close() }
}
