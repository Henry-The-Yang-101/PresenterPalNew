package com.presenterpal.app.pairing

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.io.encoding.Base64
import kotlin.test.*

class PhonePreviewCacheTest {
    private val bytes = Base64.decode("UklGRkIAAABXRUJQVlA4IDYAAABQAgCdASoIAAUAAAAAJaACdLoB+AH6AfwAB5AA/v7I9P/+EArt43+f/CAf/5Yfj+pPP/lYgAA=")
    private val contentHash = previewSha256(bytes)
    private fun manifest(sync: String = "sync", slides: List<PhonePreviewEntry> = listOf(PhonePreviewEntry("one", contentHash, 8, 5, bytes.size))): PhonePreviewManifest {
        val value = PhonePreviewManifest("deck", sync, "", slides)
        return value.copy(manifestHash = previewSha256(value.canonical().encodeToByteArray()))
    }
    private fun packet(sync: String = "sync", image: ByteArray = bytes): ByteArray {
        val header = """{"deckId":"deck","syncId":"$sync","contentHash":"$contentHash"}""".encodeToByteArray()
        return "PPW1".encodeToByteArray() + byteArrayOf(0, 0, (header.size ushr 8).toByte(), header.size.toByte()) + header + image
    }
    private fun types(sent: List<String>) = sent.map { Json.parseToJsonElement(it).jsonObject.getValue("type").jsonPrimitive.content }

    @Test
    fun `skip metadata changes reuse cached images and reject acknowledgements for old metadata`() = runTest {
        val sent = mutableListOf<String>()
        val cache = PhonePreviewCache { previewWebpSize(it) }
        val original = manifest()
        cache.receiveManifest(original, sent::add)
        cache.receiveImage(packet(), sent::add)
        val image = cache.state.value.slides.single().image
        val skipped = manifest("skipped", original.slides.map { it.copy(isSkipped = true) })
        assertNotEquals(original.manifestHash, skipped.manifestHash)
        assertFailsWith<PairingFailure> { cache.receiveManifest(skipped.copy(manifestHash = original.manifestHash), sent::add) }
        sent.clear()
        cache.receiveManifest(skipped, sent::add)
        assertTrue(cache.state.value.slides.single().isSkipped)
        assertSame(image, cache.state.value.slides.single().image)
        assertEquals(listOf("previews.ready"), types(sent))
        sent.clear()
        cache.receiveManifest(manifest("unskipped"), sent::add)
        assertFalse(cache.state.value.slides.single().isSkipped)
        assertSame(image, cache.state.value.slides.single().image)
        assertEquals(listOf("previews.ready"), types(sent))
        val legacy = Json.decodeFromString<PhonePreviewEntry>("""{"slideId":"slide"}""")
        assertFalse(legacy.isSkipped)
        val pending = manifest(slides = listOf(legacy.copy(isSkipped = true)))
        assertEquals("presenter-previews-v1\ndeck\nslide\t-\t0\t0\t0\tskipped\n", pending.canonical())
    }

    @Test
    fun `only validated images acknowledge a complete cache and reconnect reuses verified bytes`() = runTest {
        val sent = mutableListOf<String>()
        val cache = PhonePreviewCache { previewWebpSize(it) }
        cache.receiveManifest(manifest(), sent::add)
        assertEquals(listOf("previews.request"), types(sent))
        cache.receiveImage(packet(), sent::add)
        assertEquals(listOf("previews.request", "previews.received", "previews.ready"), types(sent))
        sent.clear(); cache.disconnected()
        assertEquals(1, cache.state.value.readyCount)
        cache.receiveImage(packet(), sent::add)
        assertTrue(sent.isEmpty()) // Last image stays visible; an obsolete transfer gets no receipt.
        cache.receiveManifest(manifest("fresh-challenge"), sent::add)
        assertEquals(listOf("previews.ready"), types(sent))
        cache.clear(); sent.clear()
        assertTrue(cache.state.value.slides.isEmpty())
        cache.receiveManifest(manifest("new-session"), sent::add)
        assertEquals(listOf("previews.request"), types(sent))
    }

    @Test
    fun `ready confirms the fresh challenge and exact ordered manifest using verified cached images`() = runTest {
        val sent = mutableListOf<String>()
        val cache = PhonePreviewCache { previewWebpSize(it) }
        val slides = listOf("first", "second").map { PhonePreviewEntry(it, contentHash, 8, 5, bytes.size) }
        val original = manifest(slides = slides)
        cache.receiveManifest(original, sent::add)
        cache.receiveImage(packet(), sent::add)
        sent.clear()
        val reordered = manifest("fresh-present-challenge", slides.reversed())
        assertNotEquals(original.manifestHash, reordered.manifestHash)
        assertFailsWith<PairingFailure> {
            cache.receiveManifest(reordered.copy(manifestHash = original.manifestHash), sent::add)
        }
        assertTrue(sent.isEmpty())
        cache.receiveManifest(reordered, sent::add)
        assertEquals(listOf("previews.ready"), types(sent)) // No images requested a second time.
        val payload = Json.parseToJsonElement(sent.single()).jsonObject.getValue("payload").jsonObject
        assertEquals(reordered.syncId, payload.getValue("syncId").jsonPrimitive.content)
        assertEquals(reordered.manifestHash, payload.getValue("manifestHash").jsonPrimitive.content)
        assertEquals(listOf("second", "first"), cache.state.value.slides.map { it.slideId })
    }

    @Test
    fun `stale packets and corrupt hashes never get receipts and incomplete manifests never claim ready`() = runTest {
        val sent = mutableListOf<String>()
        val cache = PhonePreviewCache { previewWebpSize(it) }
        cache.receiveManifest(manifest("current"), sent::add); sent.clear()
        cache.receiveImage(packet("old"), sent::add)
        assertTrue(sent.isEmpty())
        val corrupt = bytes.copyOf().also { it[it.lastIndex] = 1 }
        assertFailsWith<PairingFailure> { cache.receiveImage(packet("current", corrupt), sent::add) }
        assertTrue(sent.isEmpty())
        val partial = manifest("partial", listOf(PhonePreviewEntry("one", contentHash, 8, 5, bytes.size), PhonePreviewEntry("pending")))
        cache.receiveManifest(partial, sent::add); sent.clear()
        cache.receiveImage(packet("partial"), sent::add)
        assertEquals(listOf("previews.received"), types(sent))
        sent.clear()
        cache.receiveManifest(manifest("complete", partial.slides.map { it.copy(contentHash = contentHash, width = 8, height = 5, byteLength = bytes.size) }), sent::add)
        assertEquals(listOf("previews.ready"), types(sent)) // Duplicated slides reuse one verified image.
    }

    @Test
    fun `invalid manifests and undecodable images cannot release the slideshow gate`() = runTest {
        val sent = mutableListOf<String>()
        val cache = PhonePreviewCache { throw PairingFailure("Undecodable image") }
        assertFailsWith<PairingFailure> { cache.receiveManifest(manifest().copy(manifestHash = "0".repeat(64)), sent::add) }
        assertFailsWith<PairingFailure> { cache.receiveManifest(manifest(slides = List(501) { PhonePreviewEntry("slide-$it") }), sent::add) }
        assertTrue(sent.isEmpty())
        cache.receiveManifest(manifest(), sent::add); sent.clear()
        assertFailsWith<PairingFailure> { cache.receiveImage(packet(), sent::add) }
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `sha256 and static WebP dimensions match the wire contract`() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", previewSha256("abc".encodeToByteArray()))
        assertEquals(8 to 5, previewWebpSize(bytes))
        val lossless = Base64.decode("UklGRh4AAABXRUJQVlA4TBEAAAAvBwABAAdQsnoUuf+BiOh/AAA=")
        assertEquals(8 to 5, previewWebpSize(lossless))
        assertFailsWith<PairingFailure> { previewWebpSize(bytes.copyOfRange(0, bytes.size - 1)) }
    }
}
