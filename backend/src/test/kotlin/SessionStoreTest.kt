package com.presenterpal

import com.presenterpal.connection.*
import kotlin.test.*

class SessionStoreTest {
    @Test
    fun `captions require approval and the active slideshow and retain only the latest text`() {
        val store = InMemorySessionStore(testConnectionConfig().session)
        try {
            val session = store.create()
            val desktop = store.connect(session.desktopToken)
            val pending = store.requestPairing(PairingRequest(session.code, "Phone"))
            val phone = store.connect(pending.phoneToken)
            val update = CaptionUpdate("run", "First phrase")
            assertFailsWith<ConnectionFailure> { store.relayCaption(phone, update) }
            store.decide(session.desktopToken, session.sessionId, pending.requestId, true)
            store.relayCaption(phone, update)
            assertTrue(desktop.captions.tryReceive().isFailure)
            store.publishPresentation(desktop, PresentationState("run", 1, "presenting", "deck", "slide", 1, 2))
            store.relayCaption(phone, update)
            store.relayCaption(phone, update.copy(text = "Second phrase"))
            store.relayCaption(phone, update.copy(instanceId = "stale"))
            assertEquals("Second phrase", desktop.captions.tryReceive().getOrThrow().payload.captionText)
            assertTrue(desktop.captions.tryReceive().isFailure)
            store.relayCaption(phone, update.copy(text = ""))
            assertEquals("", desktop.captions.tryReceive().getOrThrow().payload.captionText)
        } finally {
            store.close()
        }
    }

    @Test
    fun `slide authorization rechecks active socket revocation and expiry on each command`() {
        var time = 0L
        val store = InMemorySessionStore(testConnectionConfig().session, now = { time })
        val session = store.create()
        store.connect(session.desktopToken)
        val pending = store.requestPairing(PairingRequest(session.code, "Phone"))
        val phone = store.connect(pending.phoneToken)
        store.decide(session.desktopToken, session.sessionId, pending.requestId, true)
        store.disconnect(phone)
        assertEquals("connection_inactive", assertFailsWith<ConnectionFailure> {
            store.relaySlide(phone, SlideCommand.NEXT)
        }.error)
        val resumed = store.connect(pending.phoneToken)
        time = session.sessionExpiresAt
        assertEquals("session_ended", assertFailsWith<ConnectionFailure> {
            store.relaySlide(resumed, SlideCommand.PREV)
        }.error)
        store.close()
    }

    @Test
    fun `rejected competing phone cannot relay and slow desktop queue stays bounded`() {
        val capacity = 8
        val store = InMemorySessionStore(testConnectionConfig().session.copy(outboundQueueCapacity = capacity))
        val session = store.create()
        val desktop = store.connect(session.desktopToken)
        val approved = store.requestPairing(PairingRequest(session.code, "Approved"))
        val rejected = store.requestPairing(PairingRequest(session.code, "Competing"))
        val phone = store.connect(approved.phoneToken)
        val competing = store.connect(rejected.phoneToken)
        store.decide(session.desktopToken, session.sessionId, approved.requestId, true)
        assertEquals("invalid_token", assertFailsWith<ConnectionFailure> {
            store.relaySlide(competing, SlideCommand.NEXT)
        }.error)
        while (desktop.events.tryReceive().isSuccess) { /* Drain lifecycle events. */ }
        repeat(capacity) { store.relaySlide(phone, SlideCommand.NEXT) }
        assertEquals("desktop_busy", assertFailsWith<ConnectionFailure> {
            store.relaySlide(phone, SlideCommand.PREV)
        }.error)
        repeat(capacity) { assertEquals("slide.next", desktop.events.tryReceive().getOrThrow().type) }
        assertTrue(desktop.events.tryReceive().isClosed)
        store.close()
    }

    @Test
    fun `approval activates one phone and invalidates code and competing credentials`() {
        val store = InMemorySessionStore(testConnectionConfig().session)
        val session = store.create()
        val desktop = store.connect(session.desktopToken)
        val first = store.requestPairing(PairingRequest(session.code, "Phone one"))
        val second = store.requestPairing(PairingRequest(session.code, "Phone two"))
        val phone = store.connect(first.phoneToken)
        assertEquals("pending", phone.events.tryReceive().getOrThrow().payload.state)
        assertEquals(403, assertFailsWith<ConnectionFailure> { store.end(first.phoneToken, session.sessionId) }.status)
        store.decide(session.desktopToken, session.sessionId, first.requestId, true)
        assertFailsWith<ConnectionFailure> { store.connect(second.phoneToken) }
        assertFailsWith<ConnectionFailure> { store.requestPairing(PairingRequest(session.code, "Third")) }
        store.disconnect(phone)
        val resumed = store.connect(first.phoneToken)
        assertEquals("approved", resumed.events.tryReceive().getOrThrow().payload.state)
        store.end(first.phoneToken, session.sessionId)
        assertFailsWith<ConnectionFailure> { store.connect(session.desktopToken) }
        assertTrue(desktop.events.tryReceive().isSuccess)
    }

    @Test
    fun `requests expire independently and rejected phones cannot reconnect`() {
        var time = 0L
        val store = InMemorySessionStore(testConnectionConfig().session, now = { time })
        val session = store.create()
        store.connect(session.desktopToken)
        val rejected = store.requestPairing(PairingRequest(session.code, "Rejected"))
        store.decide(session.desktopToken, session.sessionId, rejected.requestId, false)
        assertFailsWith<ConnectionFailure> { store.connect(rejected.phoneToken) }
        val expired = store.requestPairing(PairingRequest(session.code, "Expired"))
        time = 300_000
        store.sweep()
        assertFailsWith<ConnectionFailure> { store.connect(expired.phoneToken) }
        assertNotNull(store.requestPairing(PairingRequest(session.code, "New")))
        time = 600_000
        assertFailsWith<ConnectionFailure> { store.connect(session.desktopToken) }
    }

    @Test
    fun `requests remain valid for five minutes and late requests are capped by ten minute code expiry`() {
        var time = 0L
        val store = InMemorySessionStore(testConnectionConfig().session, now = { time })
        val session = store.create()
        val pending = store.requestPairing(PairingRequest(session.code, "Phone"))
        assertEquals(600_000, session.codeExpiresAt)
        assertEquals(300_000, pending.expiresAt)
        time = 299_999
        store.disconnect(store.connect(pending.phoneToken))
        time = 300_000
        assertFailsWith<ConnectionFailure> { store.connect(pending.phoneToken) }
        time = 599_999
        val late = store.requestPairing(PairingRequest(session.code, "Late phone"))
        assertEquals(session.codeExpiresAt, late.expiresAt)
        time = 600_000
        assertFailsWith<ConnectionFailure> { store.requestPairing(PairingRequest(session.code, "Too late")) }
        assertFailsWith<ConnectionFailure> { store.connect(late.phoneToken) }
    }

    @Test
    fun `reconnect grace preserves credentials but cannot be extended by one peer`() {
        var time = 0L
        val store = InMemorySessionStore(testConnectionConfig().session, now = { time })
        val session = store.create()
        val desktop = store.connect(session.desktopToken)
        val pending = store.requestPairing(PairingRequest(session.code, "Phone"))
        val phone = store.connect(pending.phoneToken)
        store.decide(session.desktopToken, session.sessionId, pending.requestId, true)
        store.disconnect(phone)
        time = 290_000
        store.disconnect(desktop)
        store.connect(session.desktopToken)
        time = 300_000
        assertFailsWith<ConnectionFailure> { store.connect(pending.phoneToken) }
    }

    @Test
    fun `credentials are role and session scoped and duplicate sockets are rejected`() {
        val store = InMemorySessionStore(testConnectionConfig().session)
        val first = store.create()
        val second = store.create()
        store.connect(first.desktopToken)
        assertEquals(409, assertFailsWith<ConnectionFailure> { store.connect(first.desktopToken) }.status)
        assertEquals(403, assertFailsWith<ConnectionFailure> { store.end(first.desktopToken, second.sessionId) }.status)
        val phone = store.requestPairing(PairingRequest(first.code, "Phone"))
        assertEquals(403, assertFailsWith<ConnectionFailure> {
            store.decide(phone.phoneToken, first.sessionId, phone.requestId, true)
        }.status)
        assertEquals(401, assertFailsWith<ConnectionFailure> { store.connect("unknown") }.status)
    }

    @Test
    fun `maximum session lifetime applies even while both devices are connected`() {
        var time = 0L
        val store = InMemorySessionStore(testConnectionConfig().session, now = { time })
        val session = store.create()
        store.connect(session.desktopToken)
        val pending = store.requestPairing(PairingRequest(session.code, "Phone"))
        store.connect(pending.phoneToken)
        store.decide(session.desktopToken, session.sessionId, pending.requestId, true)
        time = 14_400_000
        assertFailsWith<ConnectionFailure> { store.connect(pending.phoneToken) }
    }

    @Test
    fun `generated codes remain unique and malformed requests fail`() {
        val store = InMemorySessionStore(testConnectionConfig().session)
        val codes = List(100) { store.create().code }
        assertEquals(100, codes.toSet().size)
        assertTrue(codes.all { it.matches(Regex("[0-9]{4}")) })
        assertFailsWith<ConnectionFailure> { store.requestPairing(PairingRequest("123", "Phone")) }
        assertFailsWith<ConnectionFailure> { store.requestPairing(PairingRequest(codes.first(), "\n")) }
        store.close()
    }

    @Test
    fun `simultaneous approvals admit exactly one controller`() {
        val store = InMemorySessionStore(testConnectionConfig().session)
        val session = store.create()
        store.connect(session.desktopToken)
        val requests = List(2) { store.requestPairing(PairingRequest(session.code, "Phone $it")) }
        val executor = java.util.concurrent.Executors.newFixedThreadPool(2)
        val gate = java.util.concurrent.CountDownLatch(1)
        try {
            val results = requests.map { request -> executor.submit<Boolean> {
                gate.await()
                try {
                    store.decide(session.desktopToken, session.sessionId, request.requestId, true)
                    true
                } catch (_: ConnectionFailure) { false }
            } }
            gate.countDown()
            assertEquals(1, results.count { it.get() })
            assertEquals(1, requests.count { runCatching { store.connect(it.phoneToken) }.isSuccess })
        } finally { executor.shutdownNow(); store.close() }
    }

    @Test
    fun `pointer updates reach the approved desktop on their own queue and keep only the latest`() {
        val store = InMemorySessionStore(testConnectionConfig().session.copy(outboundQueueCapacity = 16))
        val session = store.create()
        val desktop = store.connect(session.desktopToken)
        val pending = store.requestPairing(PairingRequest(session.code, "Phone"))
        val phone = store.connect(pending.phoneToken)
        assertEquals("pairing_pending", assertFailsWith<ConnectionFailure> { store.relayPointer(phone, PointerUpdate(0.5, 0.5, "#EA4D47")) }.error)
        store.decide(session.desktopToken, session.sessionId, pending.requestId, true)
        while (desktop.events.tryReceive().isSuccess) { /* Drain lifecycle events. */ }
        store.relayPointer(phone, PointerUpdate(0.5, 0.5, "#EA4D47"))
        val event = desktop.pointer.tryReceive().getOrThrow()
        assertEquals("pointer.update", event.type)
        assertEquals(session.sessionId, event.payload.sessionId)
        assertEquals(Triple(0.5, 0.5, "#EA4D47"), Triple(event.payload.x, event.payload.y, event.payload.color))
        assertEquals(DefaultDotSize, event.payload.size)
        store.relayPointer(phone, PointerUpdate(0.5, 0.5, "#EA4D47", 48))
        assertEquals(48, desktop.pointer.tryReceive().getOrThrow().payload.size)
        repeat(1_000) { store.relayPointer(phone, PointerUpdate(it / 1_000.0, 0.5, "#EA4D47")) } // Flood.
        assertEquals(0.999, desktop.pointer.tryReceive().getOrThrow().payload.x)
        assertTrue(desktop.pointer.tryReceive().isFailure) // Only the newest was kept.
        // The flood never touched the queue that slide commands use, so the desktop is not "busy" or closed.
        assertTrue(desktop.events.tryReceive().isFailure)
        store.relaySlide(phone, SlideCommand.NEXT)
        assertEquals("slide.next", desktop.events.tryReceive().getOrThrow().type)
        store.close()
    }

    @Test
    fun `only the approved phone can send pointer updates and an offline desktop is not an error`() {
        val store = InMemorySessionStore(testConnectionConfig().session)
        val session = store.create()
        val desktop = store.connect(session.desktopToken)
        val pending = store.requestPairing(PairingRequest(session.code, "Phone"))
        val phone = store.connect(pending.phoneToken)
        store.decide(session.desktopToken, session.sessionId, pending.requestId, true)
        val update = PointerUpdate(0.1, 0.9, "#4A4AFF")
        assertEquals("forbidden", assertFailsWith<ConnectionFailure> { store.relayPointer(desktop, update) }.error)
        store.disconnect(desktop)
        store.relayPointer(phone, update) // Dropped quietly: the next update supersedes it.
        store.close()
    }

    @Test
    fun `pen commands are scoped to the approved phone and the current pen capable slide`() {
        val store = InMemorySessionStore(testConnectionConfig().session)
        val session = store.create()
        val desktop = store.connect(session.desktopToken)
        val pending = store.requestPairing(PairingRequest(session.code, "Phone"))
        val phone = store.connect(pending.phoneToken)
        val target = PenInput("run", "slide")
        val point = target.copy(x = 0.5, y = 0.25, strokeId = "stroke-1")
        assertEquals("pairing_pending", assertFailsWith<ConnectionFailure> { store.relayPen(phone, PenCommand.UPDATE, point) }.error)
        store.decide(session.desktopToken, session.sessionId, pending.requestId, true)
        assertEquals("forbidden", assertFailsWith<ConnectionFailure> { store.relayPen(desktop, PenCommand.ERASE, target) }.error)
        while (desktop.events.tryReceive().isSuccess) { /* Drain pairing events. */ }
        store.relayPen(phone, PenCommand.UPDATE, point)
        assertTrue(desktop.events.tryReceive().isFailure)
        val state = PresentationState("run", 1, "presenting", "deck", slideId = "slide", penSupported = true)
        store.publishPresentation(desktop, state)
        store.relayPen(phone, PenCommand.UPDATE, point)
        assertEquals(ConnectionEvent("pen.update", point.event(session.sessionId)), desktop.events.tryReceive().getOrThrow())
        val blue = point.copy(color = "#4A4AFF")
        store.relayPen(phone, PenCommand.UPDATE, blue)
        assertNull(desktop.events.tryReceive().getOrThrow().payload.color)
        store.publishPresentation(desktop, state.copy(seq = 2, penColorSupported = true))
        store.relayPen(phone, PenCommand.UPDATE, blue)
        assertEquals("#4A4AFF", desktop.events.tryReceive().getOrThrow().payload.color)
        store.relayPen(phone, PenCommand.ERASE, target)
        store.relayPen(phone, PenCommand.UNDO, target)
        store.relayPen(phone, PenCommand.STOP, target)
        assertEquals("pen.erase", desktop.events.tryReceive().getOrThrow().type)
        assertEquals("pen.undo", desktop.events.tryReceive().getOrThrow().type)
        assertEquals("pen.stop", desktop.events.tryReceive().getOrThrow().type)
        store.publishPresentation(desktop, state.copy(seq = 3, slideId = "next"))
        store.relayPen(phone, PenCommand.UPDATE, point)
        assertEquals("stale_pen_target", assertFailsWith<ConnectionFailure> { store.relayPen(phone, PenCommand.ERASE, target) }.error)
        assertEquals("stale_pen_target", assertFailsWith<ConnectionFailure> { store.relayPen(phone, PenCommand.UNDO, target) }.error)
        assertTrue(desktop.events.tryReceive().isFailure)
        store.close()
    }
}
