package com.presenterpal.connection

import kotlinx.coroutines.channels.Channel
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

data class SessionPolicy(
    val codeLifetimeMillis: Long,
    val requestLifetimeMillis: Long,
    val reconnectGraceMillis: Long,
    val sessionLifetimeMillis: Long,
    val maxSessions: Int,
    val maxPendingRequests: Int,
    val maxDeviceLabelCharacters: Int,
    val outboundQueueCapacity: Int,
) {
    init {
        require(maxSessions in 1..10_000) { "Session capacity must fit the four-digit code space" }
        require(maxPendingRequests > 0)
        require(maxDeviceLabelCharacters > 0 && outboundQueueCapacity > 0)
        require(codeLifetimeMillis > 0 && requestLifetimeMillis > 0 && reconnectGraceMillis > 0 && sessionLifetimeMillis > 0)
    }
}

class ClientConnection internal constructor(
    internal val credentialHash: String,
    val sessionId: String,
    val role: String,
    outboundQueueCapacity: Int,
) {
    val events = Channel<ConnectionEvent>(outboundQueueCapacity)
    private var queuedPreviewBytes = 0
    @Synchronized internal fun emitPreview(bytes: ByteArray): Boolean {
        if (queuedPreviewBytes + bytes.size > 1024 * 1024) return false
        if (!events.trySend(ConnectionEvent("previews.binary", EventPayload(), binary = bytes)).isSuccess) return false
        queuedPreviewBytes += bytes.size
        return true
    }
    @Synchronized internal fun previewSent(bytes: ByteArray) { queuedPreviewBytes -= bytes.size }

    internal fun emit(type: String, payload: EventPayload): Boolean {
        // Slow consumers cannot block other sessions or accumulate unbounded data.
        val queued = events.trySend(ConnectionEvent(type, payload)).isSuccess
        if (!queued) events.close()
        return queued
    }

    // Keep pen updates ordered with erase and stop. A dropped sample leaves the socket open.
    internal fun emitDroppable(type: String, payload: EventPayload): Boolean =
        events.trySend(ConnectionEvent(type, payload)).isSuccess

    // Pointer positions arrive many times a second and only the newest matters, so they get their
    // own queue that keeps just the latest. A burst can never fill `events`, where a full queue
    // closes the connection and slide commands and lifecycle messages wait.
    internal val pointer = Channel<ConnectionEvent>(Channel.CONFLATED)
    internal val captions = Channel<ConnectionEvent>(Channel.CONFLATED)
    internal fun emitPointer(type: String, payload: EventPayload) {
        pointer.trySend(ConnectionEvent(type, payload))
    }

    internal fun finish(type: String, payload: EventPayload) {
        emit(type, payload)
        events.close()
    }
}

interface SessionStore {
    fun create(): CreateSessionResponse
    fun requestPairing(request: PairingRequest): PairingResponse
    fun decide(token: String, sessionId: String, requestId: String, approved: Boolean)
    fun end(token: String, sessionId: String)
    fun connect(token: String): ClientConnection
    fun disconnect(connection: ClientConnection)
    fun relaySlide(connection: ClientConnection, command: SlideCommand, target: SlideTarget? = null)
    fun relayPointer(connection: ClientConnection, update: PointerUpdate)
    fun relayCaption(connection: ClientConnection, update: CaptionUpdate)
    fun relayPen(connection: ClientConnection, command: PenCommand, input: PenInput)
    fun publishPresentation(connection: ClientConnection, state: PresentationState)
    fun publishNotes(connection: ClientConnection, notes: NotesUpdate)
    fun syncPreviews(connection: ClientConnection, command: ClientCommand)
    fun sweep()
    fun close()
}

// All transitions are atomic under one short-lived lock. Socket I/O happens
// outside it; only bounded, non-suspending channel writes happen inside it.
class InMemorySessionStore(
    private val policy: SessionPolicy,
    private val now: () -> Long = System::currentTimeMillis,
) : SessionStore {
    private data class Request(
        val id: String,
        val credentialHash: String,
        val label: String,
        val phrase: String,
        val expiresAt: Long,
    )

    private data class Session(
        val id: String,
        val desktopHash: String,
        var code: String?,
        val codeExpiresAt: Long,
        val expiresAt: Long,
        val requests: MutableMap<String, Request> = mutableMapOf(),
        val connections: MutableMap<String, ClientConnection> = mutableMapOf(),
        var phoneHash: String? = null,
        var presentation: PresentationState? = null,
        var manifest: PreviewManifest? = null,
        var notes: NotesUpdate? = null,
        var requested: Set<String> = emptySet(),
        var inFlight: String? = null,
        var disconnectDeadline: Long? = null,
    )

    private data class Credential(val sessionId: String, val role: String, val requestId: String? = null)
    private val random = SecureRandom()
    private val lock = Any()
    private val sessions = mutableMapOf<String, Session>()
    private val codes = mutableMapOf<String, String>()
    private val credentials = mutableMapOf<String, Credential>()

    override fun create(): CreateSessionResponse = synchronized(lock) {
        sweepLocked()
        if (sessions.size >= policy.maxSessions) fail(503, "capacity", "Please try again later")
        var code: String
        do { code = random.nextInt(10_000).toString().padStart(4, '0') } while (code in codes)
        val token = newToken()
        val hash = hash(token)
        val session = Session(UUID.randomUUID().toString(), hash, code,
            now() + policy.codeLifetimeMillis, now() + policy.sessionLifetimeMillis)
        sessions[session.id] = session
        codes[code] = session.id
        credentials[hash] = Credential(session.id, "desktop")
        CreateSessionResponse(session.id, token, code, session.codeExpiresAt, session.expiresAt)
    }

    override fun requestPairing(request: PairingRequest): PairingResponse = synchronized(lock) {
        sweepLocked()
        if (!request.code.matches(Regex("[0-9]{4}"))) invalidCode()
        val label = request.deviceLabel.trim()
        if (label.isEmpty() || label.length > policy.maxDeviceLabelCharacters || label.any { it.isISOControl() }) {
            fail(400, "invalid_label", "Device label must contain 1 to ${policy.maxDeviceLabelCharacters} printable characters")
        }
        val session = codes[request.code]?.let(sessions::get) ?: invalidCode()
        if (session.requests.size >= policy.maxPendingRequests) {
            fail(429, "pairing_busy", "Too many pending pairing requests")
        }
        val token = newToken()
        val hash = hash(token)
        val id = UUID.randomUUID().toString()
        val phrase = List(3) { WORDS[random.nextInt(WORDS.size)] }.joinToString("-")
        val pending = Request(id, hash, label, phrase, minOf(now() + policy.requestLifetimeMillis, session.codeExpiresAt))
        session.requests[id] = pending
        credentials[hash] = Credential(session.id, "phone", id)
        session.connections[session.desktopHash]?.emit("pairing.requested", pendingPayload(session, pending))
        PairingResponse(session.id, id, token, phrase, pending.expiresAt)
    }

    override fun decide(token: String, sessionId: String, requestId: String, approved: Boolean): Unit = synchronized(lock) {
        sweepLocked()
        val (session, credential) = authorize(token, sessionId)
        if (credential.role != "desktop") fail(403, "forbidden", "Desktop approval is required")
        if (session.connections[session.desktopHash] == null) {
            fail(409, "desktop_offline", "Connect the desktop WebSocket before deciding")
        }
        val request = session.requests[requestId] ?: fail(404, "request_not_found", "Pairing request is no longer available")
        if (!approved) {
            removeRequest(session, request, "pairing.rejected")
            return@synchronized
        }
        session.phoneHash = request.credentialHash
        credentials[request.credentialHash] = Credential(session.id, "phone")
        session.requests.remove(request.id)
        session.code?.let(codes::remove)
        session.code = null
        session.requests.values.toList().forEach { removeRequest(session, it, "pairing.rejected") }
        val payload = EventPayload(sessionId = session.id, requestId = request.id, state = "approved")
        session.connections[session.desktopHash]?.emit("pairing.approved", payload)
        session.connections[request.credentialHash]?.emit("pairing.approved", payload)
        updatePresence(session)
    }

    override fun end(token: String, sessionId: String): Unit = synchronized(lock) {
        sweepLocked()
        val (session, credential) = authorize(token, sessionId)
        if (credential.requestId != null) fail(403, "forbidden", "Pending phones cannot end sessions")
        removeSession(session, "ended")
    }

    override fun connect(token: String): ClientConnection = synchronized(lock) {
        sweepLocked()
        val hash = hash(token)
        val credential = credentials[hash] ?: fail(401, "invalid_token", "Credential is invalid or expired")
        val session = sessions.getValue(credential.sessionId)
        if (hash in session.connections) fail(409, "already_connected", "This device already has an active socket")
        val connection = ClientConnection(hash, session.id, credential.role, policy.outboundQueueCapacity)
        session.connections[hash] = connection
        connection.emit("connection.ready", EventPayload(sessionId = session.id, role = credential.role,
            capabilities = if (credential.role == "desktop") listOf("presentation.state", "presentation.start",
                "presentation.stop", "previews.ws.v1", "notes.v1", "pointer.v1", "pen.v1", "pen.color.v1", "captions.v1")
                else listOf("captions.v1"),
            state = if (credential.requestId != null) "pending" else if (session.phoneHash != null) "approved" else "waiting"))
        if (credential.role == "desktop") {
            session.requests.values.forEach { connection.emit("pairing.requested", pendingPayload(session, it)) }
        }
        if (credential.requestId == null) updatePresence(session)
        if (hash == session.phoneHash) replayPresentation(session, connection)
        connection
    }

    override fun disconnect(connection: ClientConnection): Unit = synchronized(lock) {
        val session = sessions[connection.sessionId] ?: return@synchronized
        if (session.connections[connection.credentialHash] !== connection) return@synchronized
        session.requested = emptySet(); session.inFlight = null
        session.connections.remove(connection.credentialHash)
        connection.events.close()
        if (connection.credentialHash == session.desktopHash || connection.credentialHash == session.phoneHash) {
            updatePresence(session)
        }
    }

    override fun relaySlide(connection: ClientConnection, command: SlideCommand, target: SlideTarget?): Unit = synchronized(lock) {
        val session = approvedPhoneSession(connection)
        val desktop = session.connections[session.desktopHash]
            ?: fail(409, "desktop_offline", "Desktop is disconnected; this command was not queued")
        val payload = if (command == SlideCommand.GOTO) {
            val manifest = session.manifest
            val index = manifest?.slides?.indexOfFirst { it.slideId == target?.slideId } ?: -1
            if (target == null || manifest?.deckId != target.deckId || index < 0)
                fail(409, "stale_slide", "The selected slide is no longer in the current deck")
            EventPayload(sessionId = session.id, deckId = target.deckId, slideId = target.slideId, slideNumber = index + 1)
        } else EventPayload(sessionId = session.id)
        if (!desktop.emit(command.wireType, payload)) {
            fail(503, "desktop_busy", "Desktop cannot receive commands; this command was not queued")
        }
    }

    override fun relayPointer(connection: ClientConnection, update: PointerUpdate): Unit = synchronized(lock) {
        val session = approvedPhoneSession(connection)
        // Perishable and repeated: with no desktop the update is dropped, and a slow desktop only ever sees the latest.
        session.connections[session.desktopHash]?.emitPointer("pointer.update", update.event(session.id))
    }

    override fun relayCaption(connection: ClientConnection, update: CaptionUpdate): Unit = synchronized(lock) {
        val session = approvedPhoneSession(connection)
        val presentation = session.presentation ?: return@synchronized
        if (presentation.mode != "presenting" || presentation.instanceId != update.instanceId) return@synchronized
        val payload = EventPayload(sessionId = session.id, instanceId = update.instanceId, captionText = update.text)
        session.connections[session.desktopHash]?.captions?.trySend(ConnectionEvent("caption.update", payload))
    }

    override fun relayPen(connection: ClientConnection, command: PenCommand, input: PenInput): Unit = synchronized(lock) {
        val session = approvedPhoneSession(connection)
        val presentation = session.presentation
        if (presentation?.penSupported != true || presentation.instanceId != input.instanceId ||
            presentation.slideId != input.slideId) {
            if (command == PenCommand.ERASE || command == PenCommand.UNDO) {
                fail(409, "stale_pen_target", "The slide changed before the pen action could be applied.")
            }
            return@synchronized
        }
        val payload = input.event(session.id)
        val desktop = session.connections[session.desktopHash]
        val event = if (presentation.penColorSupported == true) payload else payload.copy(color = null)
        val sent = if (command == PenCommand.UNDO) desktop?.emit(command.wireType, event)
            else desktop?.emitDroppable(command.wireType, event)
        // Drawing samples are superseded by later positions. State-changing
        // commands must report delivery failure so the presenter can retry.
        if ((command == PenCommand.ERASE || command == PenCommand.UNDO) && sent != true) {
            fail(409, "pen_unavailable", "Could not apply the pen action. Try again when the desktop is connected.")
        }
    }

    private fun approvedPhoneSession(connection: ClientConnection): Session {
        // Approval/revocation and enqueueing share the same lock. Authentication
        // binds identity to the socket, but permissions are rechecked per command.
        sweepLocked()
        val session = sessions[connection.sessionId]
            ?: fail(401, "session_ended", "Session is no longer active")
        val credential = credentials[connection.credentialHash]
            ?: fail(401, "invalid_token", "Credential is no longer active")
        if (credential.sessionId != session.id || session.connections[connection.credentialHash] !== connection) {
            fail(401, "connection_inactive", "Socket is no longer the active connection")
        }
        if (credential.role != "phone") fail(403, "forbidden", "Only the approved phone can send commands")
        if (credential.requestId != null || session.phoneHash != connection.credentialHash) {
            fail(403, "pairing_pending", "Desktop approval is required before sending commands")
        }
        return session
    }

    override fun publishPresentation(connection: ClientConnection, state: PresentationState): Unit = synchronized(lock) {
        sweepLocked()
        state.validate()
        val session = sessions[connection.sessionId] ?: fail(401, "session_ended", "Session ended")
        if (connection.credentialHash != session.desktopHash || session.connections[session.desktopHash] !== connection) {
            fail(403, "forbidden", "Only the active desktop can publish presentation state")
        }
        if (session.phoneHash == null) fail(403, "pairing_pending", "Approve a phone first")
        val old = session.presentation
        if (old?.instanceId == state.instanceId && state.seq <= old.seq) return@synchronized
        session.presentation = state
        val phone = session.phoneHash?.let(session.connections::get)
        // Derive edges only from authorized, fresh observations. Repeated slide
        // samples and reconnect snapshots must not restart a phone's timer/UI.
        val lifecycle = when {
            state.mode == "presenting" && (old?.mode != "presenting" || old.instanceId != state.instanceId) -> "presentation.start"
            state.mode == "idle" && old?.mode == "presenting" -> "presentation.stop"
            else -> null
        }
        if (lifecycle != null) phone?.emit(lifecycle, state.lifecycleEvent(session.id))
        // No preview/export work or suspension separates start from this state.
        phone?.emit("presentation.state", state.event(session.id))
    }

    override fun publishNotes(connection: ClientConnection, notes: NotesUpdate): Unit = synchronized(lock) {
        sweepLocked()
        notes.validate()
        val session = sessions[connection.sessionId] ?: fail(401, "session_ended", "Session ended")
        if (connection.credentialHash != session.desktopHash || session.connections[connection.credentialHash] !== connection) {
            fail(403, "forbidden", "Only the active desktop can publish speaker notes")
        }
        if (session.phoneHash == null) fail(403, "pairing_pending", "Approve a phone first")
        // Kept for replay: a phone that connects later still receives the latest notes.
        session.notes = notes
        session.phoneHash?.let(session.connections::get)?.emit("notes.update", notes.event(session.id))
    }

    override fun syncPreviews(connection: ClientConnection, command: ClientCommand): Unit = synchronized(lock) {
        sweepLocked()
        val session = sessions[connection.sessionId] ?: fail(401, "session_ended", "Session ended")
        if (session.connections[connection.credentialHash] !== connection) fail(403, "forbidden", "Inactive socket")
        val desktopCommand = command is ClientCommand.Manifest || command is ClientCommand.Preview
        if (session.phoneHash == null || connection.credentialHash != (if (desktopCommand) session.desktopHash else session.phoneHash)) {
            fail(403, "forbidden", "Only the paired sender can synchronize previews")
        }
        val peer = session.connections[if (desktopCommand) session.phoneHash else session.desktopHash]
        fun emit(type: String, payload: EventPayload) {
            if (peer == null || !peer.emit(type, payload)) fail(409, "preview_peer_offline", "Peer unavailable; synchronize again")
        }
        val manifest = session.manifest
        fun current(syncId: String, hash: String? = null): Boolean = manifest != null &&
            manifest.syncId == syncId && (hash == null || manifest.manifestHash == hash)
        when (command) {
            is ClientCommand.Manifest -> {
                val value = command.value.validate()
                if (manifest?.syncId == value.syncId && manifest != value) fail(400, "invalid_preview", "Sync ID reused")
                session.manifest = value
                session.requested = emptySet(); session.inFlight = null
                // A disconnected phone asks for missing hashes when it reconnects.
                peer?.emit("previews.manifest", value.event(session.id))
            }
            is ClientCommand.RequestPreviews -> {
                val value = command.value
                if (!current(value.syncId, value.manifestHash)) return@synchronized
                val hashes = value.hashes.toSet()
                if (value.hashes.size > MAX_DECK_SLIDES || hashes.size != value.hashes.size ||
                    hashes.any { hash -> manifest!!.slides.none { it.contentHash == hash } }) fail(400, "invalid_preview", "Invalid requested hashes")
                session.requested = hashes; session.inFlight = null
                emit("previews.request", EventPayload(sessionId = session.id, syncId = value.syncId, manifestHash = value.manifestHash, hashes = value.hashes))
            }
            is ClientCommand.Preview -> {
                val value = command.value; val header = value.header
                if (!current(header.syncId)) return@synchronized
                val entry = manifest!!.slides.find { it.contentHash == header.contentHash }
                if (manifest.deckId != header.deckId || entry == null || entry.byteLength != value.bytes.size ||
                    entry.width != value.width || entry.height != value.height || header.contentHash !in session.requested || session.inFlight != null) {
                    fail(400, "invalid_preview", "Unexpected image or missing receipt")
                }
                if (peer == null || !peer.emitPreview(value.wire)) {
                    fail(409, "preview_peer_offline", "Phone unavailable; synchronize again")
                }
                session.inFlight = header.contentHash
            }
            is ClientCommand.ReceivedPreview -> {
                val value = command.value
                if (!current(value.syncId) || session.inFlight != value.contentHash) return@synchronized
                session.requested = session.requested - value.contentHash; session.inFlight = null
                emit("previews.received", EventPayload(sessionId = session.id, syncId = value.syncId, contentHash = value.contentHash))
            }
            is ClientCommand.PreviewsReady -> {
                val value = command.value
                if (!current(value.syncId, value.manifestHash)) return@synchronized
                if (session.requested.isNotEmpty() || session.inFlight != null || manifest!!.slides.any { it.contentHash == null }) {
                    fail(400, "invalid_preview", "Phone cache is incomplete")
                }
                emit("previews.ready", EventPayload(sessionId = session.id, syncId = value.syncId, manifestHash = value.manifestHash))
            }
            else -> fail(400, "invalid_message", "Unsupported synchronization command")
        }
    }

    private fun replayPresentation(session: Session, phone: ClientConnection) {
        session.presentation?.let { phone.emit("presentation.state", it.event(session.id)) }
        session.manifest?.let { phone.emit("previews.manifest", it.event(session.id)) }
        session.notes?.let { phone.emit("notes.update", it.event(session.id)) }
    }

    override fun sweep(): Unit = synchronized(lock) { sweepLocked() }

    override fun close(): Unit = synchronized(lock) {
        sessions.values.toList().forEach { removeSession(it, "server_shutdown") }
    }

    private fun authorize(token: String, sessionId: String): Pair<Session, Credential> {
        val credential = credentials[hash(token)] ?: fail(401, "invalid_token", "Credential is invalid or expired")
        if (credential.sessionId != sessionId) fail(403, "forbidden", "Credential belongs to another session")
        return sessions.getValue(sessionId) to credential
    }

    private fun updatePresence(session: Session) {
        val desktop = session.connections[session.desktopHash]
        val phone = session.phoneHash?.let(session.connections::get)
        desktop?.emit("peer.status", EventPayload(sessionId = session.id, peerConnected = phone != null))
        phone?.emit("peer.status", EventPayload(sessionId = session.id, peerConnected = desktop != null))
        if (session.phoneHash != null) {
            if (desktop != null && phone != null) session.disconnectDeadline = null
            else if (session.disconnectDeadline == null) session.disconnectDeadline = now() + policy.reconnectGraceMillis
        }
    }

    private fun sweepLocked() {
        val timestamp = now()
        sessions.values.toList().forEach { session ->
            val reason = when {
                timestamp >= session.expiresAt -> "session_expired"
                session.phoneHash == null && timestamp >= session.codeExpiresAt -> "code_expired"
                session.disconnectDeadline?.let { timestamp >= it } == true -> "reconnect_expired"
                else -> null
            }
            if (reason != null) removeSession(session, reason)
            else session.requests.values.toList().filter { timestamp >= it.expiresAt }
                .forEach { removeRequest(session, it, "pairing.expired") }
        }
    }

    private fun removeRequest(session: Session, request: Request, type: String) {
        session.requests.remove(request.id)
        credentials.remove(request.credentialHash)
        val payload = EventPayload(sessionId = session.id, requestId = request.id)
        session.connections.remove(request.credentialHash)?.finish(type, payload)
        session.connections[session.desktopHash]?.emit(type, payload)
    }

    private fun removeSession(session: Session, reason: String) {
        sessions.remove(session.id)
        session.code?.let(codes::remove)
        credentials.remove(session.desktopHash)
        session.phoneHash?.let(credentials::remove)
        session.requests.values.forEach { credentials.remove(it.credentialHash) }
        session.connections.values.forEach {
            it.finish("session.ended", EventPayload(sessionId = session.id, reason = reason))
        }
    }

    private fun pendingPayload(session: Session, request: Request) = EventPayload(
        sessionId = session.id, requestId = request.id, deviceLabel = request.label, matchingPhrase = request.phrase)

    private fun newToken(): String = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(ByteArray(32).also(random::nextBytes))

    private fun hash(token: String): String = Base64.getEncoder()
        .encodeToString(MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8)))

    private fun invalidCode(): Nothing = fail(404, "invalid_code", "Code is invalid or expired")
    private fun fail(status: Int, error: String, message: String): Nothing = throw ConnectionFailure(status, error, message)

    companion object {
        private val WORDS = listOf("amber", "birch", "cloud", "coral", "fern", "fjord", "grove", "hazel",
            "iris", "jade", "lake", "maple", "moss", "ocean", "pearl", "pine", "rain", "reed", "river",
            "sage", "sand", "sky", "snow", "stone", "sun", "tide", "trail", "violet", "wave", "willow", "wind", "wood")
    }
}
