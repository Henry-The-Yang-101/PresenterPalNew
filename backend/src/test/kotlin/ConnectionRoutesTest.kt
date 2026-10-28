package com.presenterpal

import com.presenterpal.connection.*
import io.ktor.client.HttpClient
import io.ktor.client.call.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.plugins.websocket.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.config.*
import io.ktor.server.testing.*
import io.ktor.websocket.*
import kotlinx.coroutines.withTimeout
import kotlin.test.*

class ConnectionRoutesTest {
    @Test
    fun `HTTP pairing and sockets complete approval heartbeat reconnect and termination`() = testApplication {
        backend()
        val api = apiClient()
        val created = api.post("/v1/sessions")
        assertEquals(HttpStatusCode.Created, created.status)
        assertEquals("no-store", created.headers[HttpHeaders.CacheControl])
        val session = created.body<CreateSessionResponse>()
        val desktop = api.connect(session.desktopToken)
        assertEquals("waiting", desktop.awaitEvent("connection.ready").payload.state)
        desktop.awaitEvent("peer.status")
        val pairing = api.pair(session.code)
        val requested = desktop.awaitEvent("pairing.requested")
        assertEquals(pairing.matchingPhrase, requested.payload.matchingPhrase)
        assertEquals(pairing.requestId, requested.payload.requestId)
        val phone = api.connect(pairing.phoneToken)
        assertEquals("pending", phone.awaitEvent("connection.ready").payload.state)
        assertEquals(HttpStatusCode.Forbidden, api.delete("/v1/sessions/${session.sessionId}") {
            bearerAuth(pairing.phoneToken)
        }.status)
        assertEquals(HttpStatusCode.NoContent, api.decide(session, pairing, true).status)
        desktop.awaitEvent("pairing.approved")
        phone.awaitEvent("pairing.approved")
        assertEquals(true, phone.awaitEvent("peer.status").payload.peerConnected)
        desktop.awaitEvent("peer.status")
        phone.send(Frame.Text("""{"v":1,"type":"heartbeat"}"""))
        phone.awaitEvent("heartbeat.ack")
        for ((type, relayed) in listOf("slide.next" to "slide.next", "slide.previous" to "slide.previous",
            "slides.next" to "slide.next", "slides.prev" to "slide.previous")) {
            phone.send(Frame.Text("""{"v":1,"type":"$type"}"""))
            assertEquals(EventPayload(sessionId = session.sessionId), desktop.awaitEvent(relayed).payload)
        }
        phone.close()
        assertEquals(false, desktop.awaitEvent("peer.status").payload.peerConnected)
        val resumed = api.connect(pairing.phoneToken)
        assertEquals("approved", resumed.awaitEvent("connection.ready").payload.state)
        resumed.awaitEvent("peer.status")
        desktop.awaitEvent("peer.status")
        resumed.send(Frame.Text("""{"v":1,"type":"slide.next"}"""))
        desktop.awaitEvent("slide.next")
        assertEquals(HttpStatusCode.NoContent, api.delete("/v1/sessions/${session.sessionId}") {
            bearerAuth(pairing.phoneToken)
        }.status)
        assertEquals("ended", desktop.awaitEvent("session.ended").payload.reason)
        resumed.awaitEvent("session.ended")
        val revoked = api.connect(session.desktopToken)
        assertEquals("invalid_token", revoked.awaitEvent("connection.error").payload.error)
    }

    @Test
    fun `rejection revokes pending socket while keeping desktop available`() = testApplication {
        backend()
        val api = apiClient()
        val session = api.post("/v1/sessions").body<CreateSessionResponse>()
        val desktop = api.connect(session.desktopToken)
        desktop.awaitEvent("connection.ready")
        val pairing = api.pair(session.code)
        val phone = api.connect(pairing.phoneToken)
        phone.awaitEvent("connection.ready")
        assertEquals(HttpStatusCode.NoContent, api.decide(session, pairing, false).status)
        phone.awaitEvent("pairing.rejected")
        desktop.awaitEvent("pairing.rejected")
        val revoked = api.connect(pairing.phoneToken)
        assertEquals("invalid_token", revoked.awaitEvent("connection.error").payload.error)
        assertNotEquals(pairing.requestId, api.pair(session.code).requestId)
        desktop.close()
    }

    @Test
    fun `desktop receives pending requests when reconnecting before approval`() = testApplication {
        backend()
        val api = apiClient()
        val session = api.post("/v1/sessions").body<CreateSessionResponse>()
        val pairing = api.pair(session.code)
        assertEquals(HttpStatusCode.Conflict, api.decide(session, pairing, true).status)
        val desktop = api.connect(session.desktopToken)
        desktop.awaitEvent("connection.ready")
        assertEquals(pairing.requestId, desktop.awaitEvent("pairing.requested").payload.requestId)
        desktop.close()
    }

    @Test
    fun `invalid authentication duplicate sockets and application messages are rejected`() = testApplication {
        backend()
        val api = apiClient()
        val session = api.post("/v1/sessions").body<CreateSessionResponse>()
        val desktop = api.connect(session.desktopToken)
        desktop.awaitEvent("connection.ready")
        val duplicate = api.connect(session.desktopToken)
        assertEquals("already_connected", duplicate.awaitEvent("connection.error").payload.error)
        val invalid = api.connect("not-a-token")
        assertEquals("invalid_token", invalid.awaitEvent("connection.error").payload.error)
        val wrongFirst = api.webSocketSession("/v1/ws")
        wrongFirst.send(Frame.Text("""{"v":1,"type":"heartbeat"}"""))
        assertEquals("invalid_authentication", wrongFirst.awaitEvent("connection.error").payload.error)
        val pairing = api.pair(session.code)
        val pending = api.connect(pairing.phoneToken)
        pending.awaitEvent("connection.ready")
        pending.send(Frame.Text("""{"v":1,"type":"slide.jump"}"""))
        assertEquals("unsupported_message", pending.awaitEvent("connection.error").payload.error)
        desktop.close()
    }

    @Test
    fun `unauthenticated sockets time out`() = testApplication {
        backend(authenticationTimeoutMillis = 100)
        val socket = apiClient().webSocketSession("/v1/ws")
        assertEquals("authentication_timeout", socket.awaitEvent("connection.error").payload.error)
    }

    @Test
    fun `pending phones and desktops cannot send slide commands`() = testApplication {
        backend()
        val api = apiClient()
        val session = api.post("/v1/sessions").body<CreateSessionResponse>()
        val desktop = api.connect(session.desktopToken)
        desktop.awaitEvent("connection.ready")
        val pairing = api.pair(session.code)
        val pending = api.connect(pairing.phoneToken)
        pending.awaitEvent("connection.ready")
        pending.send(Frame.Text("""{"v":1,"type":"slide.next"}"""))
        assertEquals("pairing_pending", pending.awaitEvent("connection.error").payload.error)
        assertEquals(CloseReason.Codes.VIOLATED_POLICY.code, withTimeout(3_000) { pending.closeReason.await() }?.code)
        desktop.send(Frame.Text("""{"v":1,"type":"slide.previous"}"""))
        assertEquals("forbidden", desktop.awaitEvent("connection.error").payload.error)
    }

    @Test
    fun `slide routing stays within its pair and forwards only canonical server fields`() = testApplication {
        backend()
        val api = apiClient()
        val first = api.approvedPair()
        val second = api.approvedPair()
        first.phone.send(Frame.Text("""{"v":1,"type":"slide.next"}"""))
        assertEquals(ConnectionEvent("slide.next", EventPayload(sessionId = first.session.sessionId)), first.desktop.nextEvent())
        second.phone.send(Frame.Text("""{"v":1,"type":"slide.previous"}"""))
        assertEquals(ConnectionEvent("slide.previous", EventPayload(sessionId = second.session.sessionId)), second.desktop.nextEvent())
        // Heartbeats act as ordering barriers: unexpected cross-pair commands
        // or command echoes would be read here rather than silently skipped.
        for (pair in listOf(first, second)) {
            for (socket in listOf(pair.desktop, pair.phone)) {
                socket.send(Frame.Text("""{"v":1,"type":"heartbeat"}"""))
                assertEquals("heartbeat.ack", socket.nextEvent().type)
            }
            // Closing desktop emits peer.status to phone; close only after both barriers.
            pair.desktop.close()
            pair.phone.close()
        }
    }

    @Test
    fun `a burst of pointer updates delivers the newest and never blocks slide commands`() = testApplication {
        backend()
        val pair = apiClient().approvedPair()
        repeat(300) { pair.phone.send(Frame.Text("""{"v":1,"type":"pointer.update","payload":{"x":${it / 300.0},"y":0.5,"color":"#EA4D47"}}""")) }
        pair.phone.send(Frame.Text("""{"v":1,"type":"slide.next"}"""))
        var slide = false; var newest = -1.0
        while (!slide || newest < 299 / 300.0) {
            val event = pair.desktop.nextEvent()
            if (event.type == "slide.next") slide = true
            if (event.type == "pointer.update") newest = event.payload.x!!
        }
        pair.desktop.send(Frame.Text("""{"v":1,"type":"heartbeat"}"""))
        assertEquals("heartbeat.ack", pair.desktop.awaitEvent("heartbeat.ack").type) // Still connected.
        pair.desktop.close()
        pair.phone.close()
    }

    @Test
    fun `invalid commands on approved phone sockets are rejected without reaching desktop`() = testApplication {
        backend()
        val api = apiClient()
        val invalid = listOf(
            """{"v":1,"type":"slides.jump"}""" to "unsupported_message",
            """{"v":2,"type":"slide.next"}""" to "invalid_message",
            """{"v":1,"type":"slide.next","payload":{"token":"fake"}}""" to "invalid_message",
            """{"v":1,"type":"slide.previous","recipient":"other"}""" to "invalid_message",
            """{"v":1,"type":"authenticate","payload":{"token":"fake"}}""" to "unsupported_message",
        )
        for ((message, error) in invalid) {
            val pair = api.approvedPair()
            pair.phone.send(Frame.Text(message))
            assertEquals(error, pair.phone.nextEvent().payload.error)
            assertEquals(CloseReason.Codes.VIOLATED_POLICY.code, withTimeout(3_000) { pair.phone.closeReason.await() }?.code)
            // No slide command precedes the resulting phone-offline notification.
            assertEquals(ConnectionEvent("peer.status", EventPayload(sessionId = pair.session.sessionId, peerConnected = false)),
                pair.desktop.nextEvent())
            api.delete("/v1/sessions/${pair.session.sessionId}") { bearerAuth(pair.session.desktopToken) }
            pair.desktop.close()
        }
    }

    @Test
    fun `desktop offline reports command failure and phone remains authenticated`() = testApplication {
        backend()
        val api = apiClient()
        val pair = api.approvedPair()
        pair.desktop.close()
        assertEquals(false, pair.phone.awaitEvent("peer.status").payload.peerConnected)
        pair.phone.send(Frame.Text("""{"v":1,"type":"slide.next"}"""))
        assertEquals("desktop_offline", pair.phone.nextEvent().payload.error)
        pair.phone.send(Frame.Text("""{"v":1,"type":"heartbeat"}"""))
        assertEquals("heartbeat.ack", pair.phone.nextEvent().type)
        val resumed = api.connect(pair.session.desktopToken)
        resumed.awaitEvent("connection.ready")
        resumed.awaitEvent("peer.status")
        pair.phone.awaitEvent("peer.status")
        resumed.send(Frame.Text("""{"v":1,"type":"heartbeat"}"""))
        assertEquals("heartbeat.ack", resumed.nextEvent().type) // Offline command was not replayed.
        pair.phone.send(Frame.Text("""{"v":1,"type":"slide.previous"}"""))
        assertEquals("slide.previous", resumed.nextEvent().type)
        resumed.close()
        pair.phone.close()
    }

    @Test
    fun `expired requests and sessions notify sockets`() = testApplication {
        var time = 0L
        val store = InMemorySessionStore(testConnectionConfig().session, now = { time })
        backend(store)
        val api = apiClient()
        val session = api.post("/v1/sessions").body<CreateSessionResponse>()
        val desktop = api.connect(session.desktopToken)
        desktop.awaitEvent("connection.ready")
        val pairing = api.pair(session.code)
        val phone = api.connect(pairing.phoneToken)
        phone.awaitEvent("connection.ready")
        time = 300_000
        store.sweep()
        phone.awaitEvent("pairing.expired")
        desktop.awaitEvent("pairing.expired")
        time = 600_000
        store.sweep()
        assertEquals("code_expired", desktop.awaitEvent("session.ended").payload.reason)
    }

    @Test
    fun `HTTP errors are structured and rate limits include retry timing`() = testApplication {
        backend()
        val api = apiClient()
        val invalid = api.post("/v1/pairing-requests") {
            contentType(ContentType.Application.Json)
            setBody(PairingRequest("nope", "Phone"))
        }
        assertEquals(HttpStatusCode.NotFound, invalid.status)
        assertEquals("invalid_code", invalid.body<ErrorResponse>().error)
        assertEquals(HttpStatusCode.Unauthorized, api.delete("/v1/sessions/unknown").status)
        val malformed = api.post("/v1/pairing-requests") {
            contentType(ContentType.Application.Json); setBody("{broken")
        }
        assertEquals(HttpStatusCode.BadRequest, malformed.status)
        assertEquals("invalid_request", malformed.body<ErrorResponse>().error)
        val oversized = api.post("/v1/pairing-requests") {
            contentType(ContentType.Application.Json); setBody("x".repeat(9_000))
        }
        assertEquals(HttpStatusCode.PayloadTooLarge, oversized.status)
        repeat(40) { assertEquals(HttpStatusCode.Created, api.post("/v1/sessions").status) }
        val limited = api.post("/v1/sessions")
        assertEquals(HttpStatusCode.TooManyRequests, limited.status)
        assertEquals("60", limited.headers[HttpHeaders.RetryAfter])
        assertEquals("rate_limited", limited.body<ErrorResponse>().error)
    }

    @Test
    fun `oversized WebSocket frames close the connection`() = testApplication {
        backend()
        val api = apiClient()
        val session = api.post("/v1/sessions").body<CreateSessionResponse>()
        val socket = api.connect(session.desktopToken)
        socket.awaitEvent("connection.ready")
        socket.send(Frame.Text("x".repeat(524_289)))
        val reason = withTimeout(3_000) { socket.closeReason.await() }
        assertNotNull(reason)
        assertEquals(CloseReason.Codes.TOO_BIG.code, reason.code)
    }

    @Test
    fun `pairing attempts are limited per code even with available IP budget`() = testApplication {
        backend()
        val api = apiClient()
        repeat(20) {
            assertEquals(HttpStatusCode.NotFound, api.post("/v1/pairing-requests") {
                contentType(ContentType.Application.Json)
                setBody(PairingRequest("1234", "Phone"))
            }.status)
        }
        val limited = api.post("/v1/pairing-requests") {
            contentType(ContentType.Application.Json)
            setBody(PairingRequest("1234", "Phone"))
        }
        assertEquals(HttpStatusCode.TooManyRequests, limited.status)
        assertEquals("60", limited.headers[HttpHeaders.RetryAfter])
    }

    @Test
    fun `phone credentials cannot approve and desktop credentials cannot cross sessions`() = testApplication {
        backend()
        val api = apiClient()
        val first = api.post("/v1/sessions").body<CreateSessionResponse>()
        val second = api.post("/v1/sessions").body<CreateSessionResponse>()
        val phone = api.pair(first.code)
        assertEquals(HttpStatusCode.Forbidden, api.post(
            "/v1/sessions/${first.sessionId}/pairing-requests/${phone.requestId}/decision") {
            bearerAuth(phone.phoneToken)
            contentType(ContentType.Application.Json)
            setBody(PairingDecision(true))
        }.status)
        assertEquals(HttpStatusCode.Forbidden, api.delete("/v1/sessions/${second.sessionId}") {
            bearerAuth(first.desktopToken)
        }.status)
        assertEquals(HttpStatusCode.NotFound, api.get("/ws/${first.code}").status)
    }

    @Test
    fun `route budgets retry timing and body limits use configuration overrides`() = testApplication {
        backend(settings = testConnectionConfig(mapOf(
            "rateLimits.windowSeconds" to "7",
            "rateLimits.sessionCreationsPerIp" to "2",
            "rateLimits.websocketConnectionsPerIp" to "1",
            "httpMaxBodyBytes" to "256",
        )))
        val api = apiClient()
        val first = api.post("/v1/sessions").body<CreateSessionResponse>()
        assertEquals(HttpStatusCode.Created, api.post("/v1/sessions").status)
        val limited = api.post("/v1/sessions")
        assertEquals(HttpStatusCode.TooManyRequests, limited.status)
        assertEquals("7", limited.headers[HttpHeaders.RetryAfter])
        val oversized = api.post("/v1/pairing-requests") {
            contentType(ContentType.Application.Json); setBody("x".repeat(257))
        }
        assertEquals(HttpStatusCode.PayloadTooLarge, oversized.status)
        val desktop = api.connect(first.desktopToken)
        desktop.awaitEvent("connection.ready")
        val socketLimited = api.webSocketSession("/v1/ws")
        assertEquals("rate_limited", socketLimited.awaitEvent("connection.error").payload.error)
        desktop.close()
    }

    @Test
    fun `presentation state and WebSocket previews stay within the approved pair and resume on reconnect`() = testApplication {
        backend()
        val api = apiClient()
        val pair = api.approvedPair()
        val other = api.approvedPair()
        val state = PresentationState("run-1", 1, "presenting", "deck", "slide-5", 5, 5)
        suspend fun publish(value: PresentationState) {
            pair.desktop.send(Frame.Text("""{"v":1,"type":"presentation.state","payload":${protocolJson.encodeToString(value)}}"""))
        }
        publish(state)
        assertEquals("presentation.start", pair.phone.nextEvent().type)
        assertEquals(state.event(pair.session.sessionId), pair.phone.nextEvent().payload)
        publish(state.copy(seq = 1, slideNumber = 4)) // Duplicate/old snapshot is ignored.
        pair.phone.send(Frame.Text("""{"v":1,"type":"heartbeat"}"""))
        assertEquals("heartbeat.ack", pair.phone.nextEvent().type)
        val manifest = manifestFixture().let { manifestFixture(slides = it.slides.map { slide -> slide.copy(isSkipped = true) }) }
        pair.desktop.send(Frame.Text("""{"v":1,"type":"previews.manifest","payload":${protocolJson.encodeToString(manifest)}}"""))
        assertEquals(manifest.event(pair.session.sessionId), pair.phone.nextEvent().payload)
        val request = PreviewRequest(manifest.syncId, manifest.manifestHash, listOf(manifest.slides[0].contentHash!!))
        pair.phone.send(Frame.Text("""{"v":1,"type":"previews.request","payload":${protocolJson.encodeToString(request)}}"""))
        assertEquals(request.hashes, pair.desktop.awaitEvent("previews.request").payload.hashes)
        pair.desktop.send(Frame.Binary(true, packetFixture()))
        assertContentEquals(packetFixture(), (withTimeout(3000) { pair.phone.incoming.receive() } as Frame.Binary).data)
        val receipt = PreviewReceived(manifest.syncId, request.hashes[0])
        pair.phone.send(Frame.Text("""{"v":1,"type":"previews.received","payload":${protocolJson.encodeToString(receipt)}}"""))
        pair.desktop.awaitEvent("previews.received")
        val ready = PreviewReady(manifest.syncId, manifest.manifestHash)
        pair.phone.send(Frame.Text("""{"v":1,"type":"previews.ready","payload":${protocolJson.encodeToString(ready)}}"""))
        pair.desktop.awaitEvent("previews.ready")
        assertEquals(HttpStatusCode.NotFound, api.get("/v1/previews/${pair.session.sessionId}/removed").status)
        pair.phone.close()
        pair.desktop.awaitEvent("peer.status")
        val resumed = api.connect(pair.phoneToken)
        resumed.awaitEvent("connection.ready"); resumed.awaitEvent("peer.status")
        assertEquals(state.event(pair.session.sessionId), resumed.nextEvent().payload)
        assertEquals(manifest.event(pair.session.sessionId), resumed.nextEvent().payload)
        publish(PresentationState("run-1", 2, "idle", "deck"))
        assertEquals("idle", resumed.awaitEvent("presentation.state").payload.mode)
        other.phone.send(Frame.Text("""{"v":1,"type":"heartbeat"}"""))
        assertEquals("heartbeat.ack", other.phone.nextEvent().type)
        resumed.close(); pair.desktop.close(); other.phone.close(); other.desktop.close()
    }

    @Test
    fun `observed lifecycle sends start immediately before state and stop once without replaying edges`() = testApplication {
        backend()
        val api = apiClient()
        val pair = api.approvedPair()
        val other = api.approvedPair()
        val playing = PresentationState("run-1", 2, "presenting", "deck", "slide-3", 3, 5)
        suspend fun publish(state: PresentationState) {
            pair.desktop.send(Frame.Text("""{"v":1,"type":"presentation.state","payload":${protocolJson.encodeToString(state)}}"""))
        }
        suspend fun expect(type: String, payload: EventPayload, phone: DefaultClientWebSocketSession = pair.phone) {
            val event = phone.nextEvent()
            assertEquals(type, event.type)
            assertEquals(payload, event.payload)
        }
        publish(PresentationState("run-1", 1, "idle", "deck"))
        assertEquals("presentation.state", pair.phone.nextEvent().type) // No stop before the first start.
        publish(playing)
        expect("presentation.start", playing.lifecycleEvent(pair.session.sessionId))
        expect("presentation.state", playing.event(pair.session.sessionId))
        publish(playing) // Duplicate start observation is dropped with its state.
        publish(playing.copy(seq = 3)) // Animation/resync: state only.
        expect("presentation.state", playing.copy(seq = 3).event(pair.session.sessionId))
        val idle = PresentationState("run-1", 4, "idle", "deck")
        publish(idle)
        expect("presentation.stop", idle.lifecycleEvent(pair.session.sessionId))
        expect("presentation.state", idle.event(pair.session.sessionId))
        publish(idle.copy(seq = 5))
        expect("presentation.state", idle.copy(seq = 5).event(pair.session.sessionId))
        val restarted = playing.copy(instanceId = "run-2", seq = 1)
        publish(restarted)
        expect("presentation.start", restarted.lifecycleEvent(pair.session.sessionId))
        expect("presentation.state", restarted.event(pair.session.sessionId))
        pair.phone.close(); pair.desktop.awaitEvent("peer.status")
        val resumed = api.connect(pair.phoneToken)
        resumed.awaitEvent("connection.ready"); resumed.awaitEvent("peer.status")
        expect("presentation.state", restarted.event(pair.session.sessionId), resumed)
        publish(restarted.copy(seq = 2))
        expect("presentation.state", restarted.copy(seq = 2).event(pair.session.sessionId), resumed)
        other.phone.send(Frame.Text("""{"v":1,"type":"heartbeat"}"""))
        assertEquals("heartbeat.ack", other.phone.nextEvent().type) // No event leaked to another pair.
        resumed.close(); pair.desktop.close(); other.phone.close(); other.desktop.close()
    }

    @Test
    fun `unapproved desktop cannot generate lifecycle events and phone cannot forge them`() = testApplication {
        backend()
        val api = apiClient()
        val session = api.post("/v1/sessions").body<CreateSessionResponse>()
        val desktop = api.connect(session.desktopToken)
        desktop.awaitEvent("connection.ready")
        desktop.send(Frame.Text("""{"v":1,"type":"presentation.state","payload":{"instanceId":"run","seq":1,"mode":"presenting","deckId":"deck"}}"""))
        assertEquals("pairing_pending", desktop.awaitEvent("connection.error").payload.error)
        for (type in listOf("presentation.start", "presentation.stop")) {
            val pair = api.approvedPair()
            pair.phone.send(Frame.Text("""{"v":1,"type":"$type","payload":{"instanceId":"run","seq":1,"deckId":"deck"}}"""))
            assertEquals("unsupported_message", pair.phone.awaitEvent("connection.error").payload.error)
            pair.desktop.close()
        }
    }

    @Test
    fun `phone cannot publish presentation state and pending phone cannot synchronize previews`() = testApplication {
        backend()
        val api = apiClient()
        val pair = api.approvedPair()
        pair.phone.send(Frame.Text("""{"v":1,"type":"presentation.state","payload":{"instanceId":"run","seq":1,"mode":"idle","deckId":"deck"}}"""))
        assertEquals("forbidden", pair.phone.nextEvent().payload.error)
        val waiting = api.post("/v1/sessions").body<CreateSessionResponse>()
        val pending = api.pair(waiting.code)
        val pendingSocket = api.connect(pending.phoneToken)
        pendingSocket.awaitEvent("connection.ready")
        pendingSocket.send(Frame.Text("""{"v":1,"type":"previews.ready","payload":{"syncId":"sync","manifestHash":"${"0".repeat(64)}"}}"""))
        assertEquals("forbidden", pendingSocket.awaitEvent("connection.error").payload.error)
        pair.desktop.close()
    }

    private fun ApplicationTestBuilder.backend(
        store: SessionStore? = null,
        settings: ConnectionConfig = testConnectionConfig(),
        authenticationTimeoutMillis: Long = settings.authenticationTimeoutMillis,
    ) {
        environment { config = MapApplicationConfig() }
        application {
            val effectiveConfig = settings.copy(authenticationTimeoutMillis = authenticationTimeoutMillis)
            configureConnectionWebsockets(effectiveConfig)
            configureConnectionRoutes(store ?: InMemorySessionStore(effectiveConfig.session), effectiveConfig)
        }
    }

    private fun ApplicationTestBuilder.apiClient() = createClient {
        install(ContentNegotiation) { json(protocolJson) }
        install(WebSockets)
    }

    private suspend fun HttpClient.connect(token: String): DefaultClientWebSocketSession {
        val socket = webSocketSession("/v1/ws")
        socket.send(Frame.Text(protocolJson.encodeToString(ClientMessage(1, "authenticate", ClientPayload(token)))))
        return socket
    }

    private suspend fun HttpClient.pair(code: String): PairingResponse = post("/v1/pairing-requests") {
        contentType(ContentType.Application.Json)
        setBody(PairingRequest(code, "Test phone"))
    }.body()

    private suspend fun HttpClient.decide(session: CreateSessionResponse, pairing: PairingResponse, approved: Boolean) =
        post("/v1/sessions/${session.sessionId}/pairing-requests/${pairing.requestId}/decision") {
            bearerAuth(session.desktopToken)
            contentType(ContentType.Application.Json)
            setBody(PairingDecision(approved))
        }

    private data class ApprovedPair(val session: CreateSessionResponse,
        val desktop: DefaultClientWebSocketSession, val phone: DefaultClientWebSocketSession, val phoneToken: String)

    private suspend fun HttpClient.approvedPair(): ApprovedPair {
        val session = post("/v1/sessions").body<CreateSessionResponse>()
        val desktop = connect(session.desktopToken)
        desktop.awaitEvent("connection.ready")
        desktop.awaitEvent("peer.status")
        val pairing = pair(session.code)
        desktop.awaitEvent("pairing.requested")
        val phone = connect(pairing.phoneToken)
        phone.awaitEvent("connection.ready")
        assertEquals(HttpStatusCode.NoContent, decide(session, pairing, true).status)
        desktop.awaitEvent("pairing.approved")
        desktop.awaitEvent("peer.status")
        phone.awaitEvent("pairing.approved")
        phone.awaitEvent("peer.status")
        return ApprovedPair(session, desktop, phone, pairing.phoneToken)
    }

    private suspend fun DefaultClientWebSocketSession.nextEvent(): ConnectionEvent = withTimeout(3_000) {
        protocolJson.decodeFromString<ConnectionEvent>((incoming.receive() as Frame.Text).readText())
    }

    private suspend fun DefaultClientWebSocketSession.awaitEvent(type: String): ConnectionEvent = withTimeout(3_000) {
        while (true) {
            val frame = incoming.receive() as Frame.Text
            val event = protocolJson.decodeFromString<ConnectionEvent>(frame.readText())
            if (event.type == type) return@withTimeout event
        }
        error("Unreachable")
    }
}
