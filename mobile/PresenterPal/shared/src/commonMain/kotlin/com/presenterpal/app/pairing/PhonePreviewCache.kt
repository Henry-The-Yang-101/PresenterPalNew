package com.presenterpal.app.pairing

import com.presenterpal.app.previews.SlidePreview
import com.presenterpal.app.previews.SlidePreviewDeck
import com.presenterpal.app.previews.SlidePreviewImage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

internal expect fun previewSha256(bytes: ByteArray): String
internal expect fun decodePreviewSize(bytes: ByteArray): Pair<Int, Int>

@Serializable
internal data class PhonePreviewEntry(val slideId: String, val contentHash: String? = null,
    val width: Int = 0, val height: Int = 0, val byteLength: Int = 0, val isSkipped: Boolean = false)

@Serializable
internal data class PhonePreviewManifest(val deckId: String, val syncId: String,
    val manifestHash: String, val slides: List<PhonePreviewEntry>) {
    fun canonical() = "presenter-previews-v1\n$deckId\n" + slides.joinToString("") {
        "${it.slideId}\t${it.contentHash ?: "-"}\t${it.width}\t${it.height}\t${it.byteLength}${if (it.isSkipped) "\tskipped" else ""}\n"
    }
}

@Serializable
private data class PreviewHeader(val deckId: String, val syncId: String, val contentHash: String)

/** Verified in-memory bytes survive reconnects within one pair, never session end. */
internal class PhonePreviewCache(private val decodeSize: (ByteArray) -> Pair<Int, Int> = ::decodePreviewSize) {
    private data class Cached(val bytes: ByteArray, val width: Int, val height: Int, val image: SlidePreviewImage)
    private val cache = mutableMapOf<String, Cached>()
    private var manifest: PhonePreviewManifest? = null
    private val mutableState = MutableStateFlow(SlidePreviewDeck())
    val state = mutableState.asStateFlow()
    private val id = Regex("[A-Za-z0-9_.-]{1,160}")
    private val hash = Regex("[a-f0-9]{64}")

    // Retain the last validated display while invalidating the transfer challenge.
    // No late packet can be acknowledged until a fresh manifest arrives.
    fun disconnected() { manifest = null }
    fun clear() { manifest = null; cache.clear(); publish() }

    private fun publish() {
        val current = manifest
        mutableState.value = if (current == null) SlidePreviewDeck() else SlidePreviewDeck(current.deckId,
            current.slides.map { entry ->
                SlidePreview(entry.slideId, entry.width, entry.height,
                    if (cached(entry)) cache[entry.contentHash]?.image else null, isSkipped = entry.isSkipped)
            })
    }

    suspend fun receiveManifest(value: PhonePreviewManifest, send: suspend (String) -> Unit) {
        if (!id.matches(value.deckId) || !id.matches(value.syncId) || !hash.matches(value.manifestHash) ||
            value.slides.size !in 1..500 || value.slides.map { it.slideId }.toSet().size != value.slides.size ||
            value.slides.any { !id.matches(it.slideId) || if (it.contentHash == null) it.width != 0 || it.height != 0 || it.byteLength != 0
                else !hash.matches(it.contentHash) || it.width !in 1..1600 || it.height !in 1..1600 || it.byteLength !in 1..523_264 } ||
            value.slides.sumOf { it.byteLength.toLong() } > 32 * 1024 * 1024 ||
            previewSha256(value.canonical().encodeToByteArray()) != value.manifestHash) invalidPreview()
        if (manifest?.deckId != null && manifest?.deckId != value.deckId) cache.clear()
        // One content hash must describe the same bytes/dimensions in every row.
        for (entries in value.slides.filter { it.contentHash != null }.groupBy { it.contentHash }.values) {
            if (entries.map { Triple(it.width, it.height, it.byteLength) }.toSet().size != 1) invalidPreview()
        }
        manifest = value
        val complete = value.slides.all { it.contentHash != null }
        if (complete) cache.keys.retainAll(value.slides.mapNotNull { it.contentHash }.toSet())
        val missing = value.slides.filter { entry -> entry.contentHash != null && !cached(entry) }
            .map { it.contentHash!! }.distinct()
        publish()
        if (missing.isNotEmpty()) send(message("previews.request", buildJsonObject {
            put("syncId", value.syncId); put("manifestHash", value.manifestHash)
            put("hashes", JsonArray(missing.map(::JsonPrimitive)))
        })) else confirm(send)
    }

    suspend fun receiveImage(wire: ByteArray, send: suspend (String) -> Unit) {
        if (wire.size !in 9..524_288 || wire.copyOfRange(0, 4).decodeToString() != "PPW1") invalidPreview()
        var length = 0L
        for (i in 4..7) length = (length shl 8) or (wire[i].toLong() and 255)
        if (length !in 1..1016 || length + 8 >= wire.size) invalidPreview()
        val header = Json.decodeFromString<PreviewHeader>(wire.decodeToString(8, 8 + length.toInt(), throwOnInvalidSequence = true))
        if (!id.matches(header.deckId) || !id.matches(header.syncId) || !hash.matches(header.contentHash)) invalidPreview()
        val current = manifest ?: return
        if (header.deckId != current.deckId || header.syncId != current.syncId) return // Stale transfer, no receipt.
        val entry = current.slides.firstOrNull { it.contentHash == header.contentHash } ?: invalidPreview()
        val bytes = wire.copyOfRange(8 + length.toInt(), wire.size)
        if (bytes.size != entry.byteLength || previewSha256(bytes) != header.contentHash ||
            previewWebpSize(bytes) != (entry.width to entry.height) || decodeSize(bytes) != (entry.width to entry.height)) invalidPreview()
        if (cache.values.sumOf { it.bytes.size.toLong() } - (cache[header.contentHash]?.bytes?.size ?: 0) + bytes.size > 32 * 1024 * 1024) invalidPreview()
        cache[header.contentHash] = Cached(bytes, entry.width, entry.height, SlidePreviewImage(header.contentHash, bytes))
        publish()
        send(message("previews.received", buildJsonObject {
            put("syncId", current.syncId); put("contentHash", header.contentHash)
        }))
        confirm(send)
    }

    private fun cached(entry: PhonePreviewEntry): Boolean {
        val image = cache[entry.contentHash ?: return false] ?: return false
        return image.bytes.size == entry.byteLength && image.width == entry.width && image.height == entry.height
    }

    private suspend fun confirm(send: suspend (String) -> Unit) {
        val current = manifest ?: return
        if (current.slides.all { it.contentHash != null && cached(it) }) send(message("previews.ready", buildJsonObject {
            put("syncId", current.syncId); put("manifestHash", current.manifestHash)
        }))
    }

    private fun message(type: String, payload: JsonObject) = buildJsonObject {
        put("v", 1); put("type", type); put("payload", payload)
    }.toString()
}

private fun invalidPreview(): Nothing = throw PairingFailure("Preview synchronization failed. Reconnect to retry.")

// Bound dimensions before decoding pixels; accept the static WebP variants in
// previews.ws.v1 and reject animation, truncated chunks, and oversized canvases.
internal fun previewWebpSize(bytes: ByteArray): Pair<Int, Int> {
    fun text(offset: Int) = bytes.decodeToString(offset, offset + 4)
    fun u32(offset: Int): Long = (0..3).fold(0L) { n, i -> n or ((bytes[offset + i].toLong() and 255) shl (i * 8)) }
    fun u24(offset: Int) = (0..2).fold(0) { n, i -> n or ((bytes[offset + i].toInt() and 255) shl (i * 8)) }
    fun u16(offset: Int) = (bytes[offset].toInt() and 255) or ((bytes[offset + 1].toInt() and 255) shl 8)
    if (bytes.size !in 26..523_264 || text(0) != "RIFF" || text(8) != "WEBP" || u32(4) + 8 != bytes.size.toLong()) invalidPreview()
    var offset = 12
    var canvas: Pair<Int, Int>? = null
    var image: Pair<Int, Int>? = null
    while (offset < bytes.size) {
        if (offset + 8 > bytes.size) invalidPreview()
        val kind = text(offset); val length = u32(offset + 4); val start = offset + 8
        val end = start.toLong() + length + (length and 1)
        if (end > bytes.size || (length and 1 == 1L && bytes[end.toInt() - 1] != 0.toByte())) invalidPreview()
        when (kind) {
            "VP8X" -> {
                if (offset != 12 || length != 10L || bytes[start].toInt() and 2 != 0) invalidPreview()
                canvas = (u24(start + 4) + 1) to (u24(start + 7) + 1)
            }
            "VP8 " -> {
                if (image != null || length < 10 || bytes[start].toInt() and 1 != 0 || u24(start + 3) != 0x2a019d) invalidPreview()
                image = (u16(start + 6) and 0x3fff) to (u16(start + 8) and 0x3fff)
            }
            "VP8L" -> {
                if (image != null || length < 5 || bytes[start] != 0x2f.toByte()) invalidPreview()
                val bits = u32(start + 1)
                if (bits shr 29 != 0L) invalidPreview()
                image = ((bits and 0x3fff).toInt() + 1) to (((bits shr 14) and 0x3fff).toInt() + 1)
            }
            "ANIM", "ANMF" -> invalidPreview()
        }
        offset = end.toInt()
    }
    val size = image ?: invalidPreview()
    if ((canvas != null && canvas != size) || size.first !in 1..1600 || size.second !in 1..1600) invalidPreview()
    return size
}
