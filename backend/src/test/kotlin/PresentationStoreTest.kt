package com.presenterpal

import com.presenterpal.connection.*
import java.nio.ByteBuffer
import kotlin.test.*

fun previewFixture() = PresentationStoreTest::class.java.getResourceAsStream("/preview-lossy.webp")!!.readBytes()
fun manifestFixture(sync: String = "sync", slides: List<PreviewEntry> = listOf(PreviewEntry("slide", sha256(previewFixture()), 8, 5, previewFixture().size))): PreviewManifest {
    val manifest = PreviewManifest("deck", sync, "", slides)
    return manifest.copy(manifestHash = sha256(manifest.canonical().toByteArray()))
}
fun packetFixture(sync: String = "sync", bytes: ByteArray = previewFixture()): ByteArray {
    val header = protocolJson.encodeToString(PreviewHeader("deck", sync, sha256(bytes))).toByteArray()
    return "PPW1".toByteArray() + ByteBuffer.allocate(4).putInt(header.size).array() + header + bytes
}
class PresentationStoreTest {
    @Test fun `skip status is relayed and bound to the manifest hash while legacy defaults remain valid`() {
        val original = manifestFixture(slides = listOf(PreviewEntry("slide")))
        assertEquals("presenter-previews-v1\ndeck\nslide\t-\t0\t0\t0\n", original.canonical())
        val skipped = manifestFixture(slides = listOf(PreviewEntry("slide", isSkipped = true)))
        assertEquals("presenter-previews-v1\ndeck\nslide\t-\t0\t0\t0\tskipped\n", skipped.canonical())
        assertNotEquals(original.manifestHash, skipped.manifestHash)
        assertFailsWith<ConnectionFailure> { original.copy(slides = skipped.slides).validate() }
        skipped.validate()
        val event = protocolJson.decodeFromString<ConnectionEvent>(protocolJson.encodeToString(
            ConnectionEvent("previews.manifest", skipped.event("session"))))
        assertTrue(event.payload.slides!!.single().isSkipped)
        val legacy = protocolJson.decodeFromString<PreviewEntry>("""{"slideId":"slide"}""")
        assertFalse(legacy.isSkipped)
    }
    @Test fun `static WebP variants and packet integrity are validated`() {
        for (kind in listOf("lossy", "lossless", "alpha")) {
            val bytes = javaClass.getResourceAsStream("/preview-$kind.webp")!!.readBytes()
            assertEquals(8 to 5, webpDimensions(bytes))
            assertEquals(8, decodePreviewPacket(packetFixture(bytes = bytes)).width)
        }
        for (bytes in listOf(packetFixture().dropLast(1).toByteArray(), packetFixture().also { it[it.lastIndex] = 1 },
            ByteArray(MAX_PREVIEW_MESSAGE_BYTES + 1), "<svg/>".toByteArray())) {
            assertFailsWith<ConnectionFailure> { decodePreviewPacket(bytes) }
        }
    }
    @Test fun `manifest binds ordering membership dimensions and image hashes`() {
        val first = manifestFixture()
        val two = manifestFixture(slides = first.slides + first.slides[0].copy(slideId = "duplicate"))
        assertNotEquals(first.manifestHash, two.manifestHash)
        assertNotEquals(two.manifestHash, manifestFixture(slides = two.slides.reversed()).manifestHash)
        assertFailsWith<ConnectionFailure> { two.copy(slides = two.slides.reversed()).validate() }
        assertFailsWith<ConnectionFailure> { manifestFixture(slides = first.slides + first.slides).validate() }
    }
    @Test fun `only paired peers may sync and stale acknowledgements cannot approve a new manifest`() {
        val store = InMemorySessionStore(testConnectionConfig().session)
        val session = store.create(); val desktop = store.connect(session.desktopToken)
        val pair = store.requestPairing(PairingRequest(session.code, "Phone")); val phone = store.connect(pair.phoneToken)
        val manifest = manifestFixture()
        assertFailsWith<ConnectionFailure> { store.syncPreviews(phone, ClientCommand.PreviewsReady(PreviewReady("sync", manifest.manifestHash))) }
        store.decide(session.desktopToken, session.sessionId, pair.requestId, true)
        assertFailsWith<ConnectionFailure> { store.syncPreviews(phone, ClientCommand.Manifest(manifest)) }
        store.syncPreviews(desktop, ClientCommand.Manifest(manifest))
        store.syncPreviews(phone, ClientCommand.RequestPreviews(PreviewRequest("sync", manifest.manifestHash, listOf(manifest.slides[0].contentHash!!))))
        assertFailsWith<ConnectionFailure> { store.syncPreviews(phone, ClientCommand.PreviewsReady(PreviewReady("sync", manifest.manifestHash))) }
        store.syncPreviews(desktop, ClientCommand.Preview(decodePreviewPacket(packetFixture())))
        assertFailsWith<ConnectionFailure> { store.syncPreviews(desktop, ClientCommand.Preview(decodePreviewPacket(packetFixture()))) }
        store.syncPreviews(phone, ClientCommand.ReceivedPreview(PreviewReceived("sync", manifest.slides[0].contentHash!!)))
        while (desktop.events.tryReceive().isSuccess) { }
        val replacement = manifestFixture("new-sync")
        store.syncPreviews(desktop, ClientCommand.Manifest(replacement))
        store.syncPreviews(phone, ClientCommand.PreviewsReady(PreviewReady("sync", manifest.manifestHash)))
        assertTrue(desktop.events.tryReceive().isFailure)
        store.syncPreviews(phone, ClientCommand.PreviewsReady(PreviewReady("new-sync", "0".repeat(64))))
        assertTrue(desktop.events.tryReceive().isFailure) // A current nonce alone does not confirm this deck.
        store.syncPreviews(phone, ClientCommand.PreviewsReady(PreviewReady("new-sync", replacement.manifestHash)))
        val ready = desktop.events.tryReceive().getOrThrow()
        assertEquals("previews.ready", ready.type)
        assertEquals(replacement.syncId, ready.payload.syncId)
        assertEquals(replacement.manifestHash, ready.payload.manifestHash)
        store.disconnect(desktop)
        assertFailsWith<ConnectionFailure> { store.syncPreviews(desktop, ClientCommand.Manifest(manifest)) }
        store.close()
    }
}
