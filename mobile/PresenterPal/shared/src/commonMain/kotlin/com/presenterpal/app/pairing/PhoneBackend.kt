package com.presenterpal.app.pairing

import com.presenterpal.app.notes.SlideNotes
import com.presenterpal.app.previews.SlidePreviewDeck
import com.presenterpal.app.previews.emptySlidePreviewDeck
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.*
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*
import io.ktor.websocket.*
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

const val BACKEND_URL = "https://refused-stickers-sustained-invest.trycloudflare.com"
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
    val capabilities: List<String>? = null,
    val peerConnected: Boolean? = null, val error: String? = null, val reason: String? = null,
    val instanceId: String? = null, val seq: Long? = null, val deckId: String? = null,
    val mode: String? = null,
    val slideId: String? = null, val nextSlideId: String? = null,
    val slideNumber: Int? = null, val slideCount: Int? = null,
    val notes: List<SlideNotes>? = null,
    val penSupported: Boolean? = null,
    val penColorSupported: Boolean? = null,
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
data class SlideTarget(val deckId: String, val slideId: String)
@Serializable
private data class JumpMessage(val payload: SlideTarget, val type: String = "slide.goto", val v: Int = 1)

@Serializable
private data class SlideMessage(val type: String, val v: Int = 1)

/** Laser position as a fraction of the slide (0,0 top-left), and its colour as `#RRGGBB`. */
@Serializable
data class PointerUpdate(val x: Double, val y: Double, val color: String, val size: Int)

@Serializable
private data class PointerMessage(val payload: PointerUpdate, val type: String = "pointer.update", val v: Int = 1)

@Serializable
internal data class CaptionMessage(val payload: CaptionUpdate, val type: String = "caption.update", val v: Int = 1)

@Serializable
data class CaptionUpdate(val instanceId: String, val text: String)

data class PenTarget(val instanceId: String, val slideId: String, val colorSupported: Boolean = false)

enum class PenCommand(val wireType: String) {
    UPDATE("pen.update"), STOP("pen.stop"), ERASE("pen.erase"), UNDO("pen.undo"),
}

@Serializable
data class PenInput(
    val instanceId: String, val slideId: String,
    val x: Double? = null, val y: Double? = null, val strokeId: String? = null,
    val color: String? = null,
)

@Serializable
private data class PenMessage(val type: String, val payload: PenInput, val v: Int = 1)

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
    suspend fun jump(target: SlideTarget)
    suspend fun caption(update: CaptionUpdate)
    suspend fun pointer(update: PointerUpdate)
    suspend fun pen(command: PenCommand, input: PenInput)
    suspend fun close()
}

interface PhoneBackend {
    val slidePreviews: StateFlow<SlidePreviewDeck> get() = emptySlidePreviewDeck
    fun clearSlidePreviews() {}
    suspend fun requestPairing(code: String, deviceLabel: String): PhoneCredential
    suspend fun connect(credential: PhoneCredential): PhoneSocket
    suspend fun end(credential: PhoneCredential)
    fun close()
}

class KtorPhoneBackend(private val baseUrl: String = BACKEND_URL) : PhoneBackend {
    private val previews = PhonePreviewCache()
    override val slidePreviews: StateFlow<SlidePreviewDeck> get() = previews.state
    override fun clearSlidePreviews() { previews.clear(); previewSession = null }
    private var previewSession: String? = null
    private val client = HttpClient {
        install(WebSockets)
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
        if (previewSession != credential.sessionId) { previews.clear(); previewSession = credential.sessionId }
        previews.disconnected()
        val session = withTimeout(15_000) {
            client.webSocketSession(urlString = "${baseUrl.replace("https:", "wss:").replace("http:", "ws:")}/v1/ws")
        }
        try {
            session.send(Frame.Text(pairingJson.encodeToString(Authentication(TokenPayload(credential.phoneToken)))))
        } catch (error: Throwable) { session.cancel(); throw error }
        return object : PhoneSocket {
            var approved = false
            override suspend fun receive(): PhoneEvent? {
                while (true) {
                    val frame = session.incoming.receiveCatching().getOrNull() ?: return null
                    val send: suspend (String) -> Unit = { session.send(Frame.Text(it)) }
                    when (frame) {
                        is Frame.Binary -> {
                            if (!approved) throw PairingFailure("Unexpected preview before approval.", terminal = true)
                            previews.receiveImage(frame.data, send)
                        }
                        is Frame.Text -> {
                            val text = frame.readText()
                            val event = pairingJson.decodeFromString<PhoneEvent>(text)
                            if (event.v != 1 || (event.payload.sessionId != null && event.payload.sessionId != credential.sessionId)) {
                                throw PairingFailure("Unexpected server response. Pair again.", terminal = true)
                            }
                            if (event.type == "connection.ready") approved = event.payload.state == "approved"
                            if (event.type == "pairing.approved") approved = true
                            if (event.type == "previews.manifest") {
                                if (!approved || event.payload.sessionId != credential.sessionId) throw PairingFailure("Unexpected preview before approval.", terminal = true)
                                val payload = pairingJson.parseToJsonElement(text).jsonObject["payload"] ?: throw PairingFailure("Missing preview manifest.")
                                previews.receiveManifest(pairingJson.decodeFromJsonElement(PhonePreviewManifest.serializer(), payload), send)
                            }
                            if (event.type in listOf("session.ended", "pairing.rejected", "pairing.expired")) previews.clear()
                            return event
                        }
                        else -> throw PairingFailure("Unexpected server message. Pair again.", terminal = true)
                    }
                }
            }
            override suspend fun heartbeat() { session.send(Frame.Text("""{"v":1,"type":"heartbeat"}""")) }
            override suspend fun navigate(command: PhoneSlideCommand) {
                session.send(Frame.Text(pairingJson.encodeToString(SlideMessage(command.wireType))))
            }
            override suspend fun jump(target: SlideTarget) {
                session.send(Frame.Text(pairingJson.encodeToString(JumpMessage(target))))
            }
            override suspend fun caption(update: CaptionUpdate) {
                session.send(Frame.Text(pairingJson.encodeToString(CaptionMessage(update))))
            }

            override suspend fun pointer(update: PointerUpdate) {
                session.send(Frame.Text(pairingJson.encodeToString(PointerMessage(update))))
            }
            override suspend fun pen(command: PenCommand, input: PenInput) {
                session.send(Frame.Text(pairingJson.encodeToString(PenMessage(command.wireType, input))))
            }
            override suspend fun close() { previews.disconnected(); session.close(); session.cancel() }
        }
    }

    override suspend fun end(credential: PhoneCredential) {
        val response = client.delete("$baseUrl/v1/sessions/${credential.sessionId.encodeURLPath()}") {
            bearerAuth(credential.phoneToken)
        }
        if (response.status.value !in listOf(204, 401, 404)) {
            throw PairingFailure("Could not end the session. Check your connection and try again.")
        }
        previews.clear(); previewSession = null
    }

    override fun close() { previews.clear(); previewSession = null; client.close() }
}
