package com.presenterpal

import com.presenterpal.connection.*
import kotlin.test.*
import java.util.Base64

class PresentationStoreTest {
    private val png = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jWZkAAAAASUVORK5CYII=")

    @Test
    fun `preview eviction and presentation replacement invalidate old download paths`() {
        val store = InMemorySessionStore(testConnectionConfig().session)
        val session = store.create()
        val desktop = store.connect(session.desktopToken)
        val phone = store.requestPairing(PairingRequest(session.code, "Phone"))
        store.decide(session.desktopToken, session.sessionId, phone.requestId, true)
        store.publishPresentation(desktop, PresentationState("run", 1, "presenting", "deck", "slide-0", 1, 20))
        val first = store.uploadPreview(session.desktopToken, session.sessionId, "run", "slide-0", png)
        repeat(12) { store.uploadPreview(session.desktopToken, session.sessionId, "run", "slide-${it + 1}", png) }
        assertEquals("preview_not_found", assertFailsWith<ConnectionFailure> {
            store.downloadPreview(phone.phoneToken, session.sessionId, first.previewId)
        }.error)
        val last = store.uploadPreview(session.desktopToken, session.sessionId, "run", "slide-12", png)
        assertContentEquals(png, store.downloadPreview(phone.phoneToken, session.sessionId, last.previewId).bytes)
        store.publishPresentation(desktop, PresentationState("new-run", 1, "presenting", "deck"))
        assertFailsWith<ConnectionFailure> { store.downloadPreview(phone.phoneToken, session.sessionId, last.previewId) }
        assertEquals("stale_presentation", assertFailsWith<ConnectionFailure> {
            store.uploadPreview(session.desktopToken, session.sessionId, "run", "slide-1", png)
        }.error)
        store.disconnect(desktop)
        assertEquals("forbidden", assertFailsWith<ConnectionFailure> {
            store.publishPresentation(desktop, PresentationState("new-run", 2, "idle", "deck"))
        }.error)
        store.end(phone.phoneToken, session.sessionId)
        assertFailsWith<ConnectionFailure> { store.downloadPreview(phone.phoneToken, session.sessionId, last.previewId) }
        store.close()
    }

    @Test
    fun `preview validation rejects SVG oversized data and excessive dimensions`() {
        for (bytes in listOf("<svg/>".toByteArray(), ByteArray(MAX_PREVIEW_BYTES + 1),
            png.copyOf().also { java.nio.ByteBuffer.wrap(it, 16, 4).putInt(100_000) })) {
            assertEquals("invalid_preview", assertFailsWith<ConnectionFailure> {
                previewMetadata("session", "run", "slide", bytes)
            }.error)
        }
        val first = previewMetadata("session", "run", "slide-1", png)
        val second = previewMetadata("session", "run", "slide-2", png)
        assertEquals(first.contentHash, second.contentHash)
        assertNotEquals(first.previewId, second.previewId) // Identical blank slides retain separate metadata.
    }
}
