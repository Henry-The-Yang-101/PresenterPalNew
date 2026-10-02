package com.presenterpal

import com.presenterpal.connection.*
import kotlin.test.*

class SessionStoreTest {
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
}
