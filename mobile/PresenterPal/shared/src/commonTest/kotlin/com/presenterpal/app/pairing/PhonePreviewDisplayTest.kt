package com.presenterpal.app.pairing

import kotlinx.coroutines.test.runTest
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class PhonePreviewDisplayTest {
    private val bytes = Base64.decode("UklGRkIAAABXRUJQVlA4IDYAAABQAgCdASoIAAUAAAAAJaACdLoB+AH6AfwAB5AA/v7I9P/+EArt43+f/CAf/5Yfj+pPP/lYgAA=")
    private val hash = previewSha256(bytes)

    private fun manifest(sync: String, ids: List<String>): PhonePreviewManifest {
        val value = PhonePreviewManifest("deck", sync, "", ids.map { PhonePreviewEntry(it, hash, 8, 5, bytes.size) })
        return value.copy(manifestHash = previewSha256(value.canonical().encodeToByteArray()))
    }

    @Test
    fun galleryUsesExactManifestOrderAndOnlyPublishesValidatedImages() = runTest {
        val cache = PhonePreviewCache { previewWebpSize(it) }
        val send: suspend (String) -> Unit = {}
        cache.receiveManifest(manifest("first", listOf("a", "duplicate", "b")), send)
        assertEquals(listOf("a", "duplicate", "b"), cache.state.value.slides.map { it.slideId })
        assertEquals(0, cache.state.value.readyCount)
        val header = """{"deckId":"deck","syncId":"first","contentHash":"$hash"}""".encodeToByteArray()
        cache.receiveImage("PPW1".encodeToByteArray() + byteArrayOf(0, 0, 0, header.size.toByte()) + header + bytes, send)
        val image = cache.state.value.slides.first().image!!
        assertEquals(3, cache.state.value.readyCount)
        assertSame(image, cache.state.value.slides[1].image)

        cache.receiveManifest(manifest("reorder", listOf("b", "a")), send)
        assertEquals(listOf("b", "a"), cache.state.value.slides.map { it.slideId })
        assertSame(image, cache.state.value.slides.first().image)
        val dirty = PhonePreviewManifest("deck", "dirty", "", listOf(PhonePreviewEntry("a")))
        cache.receiveManifest(dirty.copy(manifestHash = previewSha256(dirty.canonical().encodeToByteArray())), send)
        assertNull(cache.state.value.slides.first().image)
        cache.disconnected()
        assertEquals(listOf("a"), cache.state.value.slides.map { it.slideId })
        assertNull(cache.state.value.slides.first().image) // Keep the latest manifest, not an older image.
        cache.receiveManifest(manifest("reconnect", listOf("a")), send)
        assertSame(image, cache.state.value.slides.first().image)
        cache.clear()
        assertEquals(0, cache.state.value.slides.size)
        cache.receiveManifest(manifest("new-session", listOf("a")), send)
        assertEquals(0, cache.state.value.readyCount)
    }
}
