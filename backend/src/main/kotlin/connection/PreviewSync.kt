package com.presenterpal.connection

import kotlinx.serialization.Serializable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

const val MAX_PREVIEW_MESSAGE_BYTES = 524_288
const val MAX_PREVIEW_BYTES = MAX_PREVIEW_MESSAGE_BYTES - 1024
const val MAX_DECK_BYTES = 32 * 1024 * 1024
const val MAX_DECK_SLIDES = 500
fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
fun validHash(hash: String) = hash.matches(Regex("[a-f0-9]{64}"))
private fun invalidPreview(): Nothing = throw ConnectionFailure(400, "invalid_preview", "Invalid bounded static WebP preview")

@Serializable
data class PreviewEntry(val slideId: String, val contentHash: String? = null, val width: Int = 0, val height: Int = 0, val byteLength: Int = 0,
    val isSkipped: Boolean = false)
@Serializable
data class PreviewManifest(val deckId: String, val syncId: String, val manifestHash: String, val slides: List<PreviewEntry>) {
    fun canonical() = "presenter-previews-v1\n$deckId\n" + slides.joinToString("") {
        "${it.slideId}\t${it.contentHash ?: "-"}\t${it.width}\t${it.height}\t${it.byteLength}${if (it.isSkipped) "\tskipped" else ""}\n"
    }
    fun validate(): PreviewManifest {
        if (!validPresentationId(deckId) || !validPresentationId(syncId) || !validHash(manifestHash) ||
            slides.size !in 1..MAX_DECK_SLIDES || slides.map { it.slideId }.toSet().size != slides.size ||
            slides.any { !validPresentationId(it.slideId) || if (it.contentHash == null) it.width != 0 || it.height != 0 || it.byteLength != 0
                else !validHash(it.contentHash) || it.width !in 1..1600 || it.height !in 1..1600 || it.byteLength !in 1..MAX_PREVIEW_BYTES } ||
            slides.sumOf { it.byteLength.toLong() } > MAX_DECK_BYTES || sha256(canonical().toByteArray()) != manifestHash) invalidPreview()
        return this
    }
    fun event(sessionId: String) = EventPayload(sessionId = sessionId, deckId = deckId, syncId = syncId, manifestHash = manifestHash, slides = slides)
}
@Serializable
data class PreviewRequest(val syncId: String, val manifestHash: String, val hashes: List<String>)
@Serializable
data class PreviewReceived(val syncId: String, val contentHash: String)
@Serializable
data class PreviewReady(val syncId: String, val manifestHash: String)
@Serializable
data class PreviewHeader(val deckId: String, val syncId: String, val contentHash: String)
data class PreviewPacket(val header: PreviewHeader, val bytes: ByteArray, val width: Int, val height: Int, val wire: ByteArray)

// PPW1 + uint32 BE JSON header length + UTF-8 header + raw WebP. The
// complete WebSocket message, including its header, must fit 512 KiB.
fun decodePreviewPacket(wire: ByteArray): PreviewPacket {
    if (wire.size !in 9..MAX_PREVIEW_MESSAGE_BYTES || String(wire, 0, 4, Charsets.US_ASCII) != "PPW1") invalidPreview()
    val size = ByteBuffer.wrap(wire, 4, 4).int
    if (size !in 1..1016 || 8 + size >= wire.size) invalidPreview()
    val header = try { protocolJson.decodeFromString<PreviewHeader>(String(wire, 8, size, Charsets.UTF_8)) }
        catch (_: Exception) { invalidPreview() }
    if (!validPresentationId(header.deckId) || !validPresentationId(header.syncId) || !validHash(header.contentHash)) invalidPreview()
    val bytes = wire.copyOfRange(8 + size, wire.size)
    if (bytes.size > MAX_PREVIEW_BYTES || sha256(bytes) != header.contentHash) invalidPreview()
    val (width, height) = webpDimensions(bytes)
    return PreviewPacket(header, bytes, width, height, wire)
}

// Validate RIFF boundaries and static image headers without decompressing pixels.
// https://developers.google.com/speed/webp/docs/riff_container
fun webpDimensions(bytes: ByteArray): Pair<Int, Int> {
    fun text(offset: Int) = String(bytes, offset, 4, Charsets.US_ASCII)
    fun u32(offset: Int) = ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL
    fun u24(offset: Int) = (bytes[offset].toInt() and 255) or ((bytes[offset + 1].toInt() and 255) shl 8) or ((bytes[offset + 2].toInt() and 255) shl 16)
    fun u16(offset: Int) = (bytes[offset].toInt() and 255) or ((bytes[offset + 1].toInt() and 255) shl 8)
    if (bytes.size !in 26..MAX_PREVIEW_BYTES || text(0) != "RIFF" || text(8) != "WEBP" || u32(4) + 8 != bytes.size.toLong()) invalidPreview()
    var offset = 12
    var canvas: Pair<Int, Int>? = null
    var image: Pair<Int, Int>? = null
    while (offset < bytes.size) {
        if (offset + 8 > bytes.size) invalidPreview()
        val kind = text(offset); val length = u32(offset + 4)
        val start = offset + 8
        val end = start.toLong() + length + (length and 1)
        if (end > bytes.size || (length and 1 == 1L && bytes[end.toInt() - 1] != 0.toByte())) invalidPreview()
        when (kind) {
            "VP8X" -> {
                if (offset != 12 || length != 10L || bytes[start].toInt() and 2 != 0) invalidPreview()
                canvas = (u24(start + 4) + 1) to (u24(start + 7) + 1)
            }
            "VP8 " -> {
                if (image != null || length < 10 || bytes[start].toInt() and 1 != 0 ||
                    u24(start + 3) != 0x2a019d) invalidPreview()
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
    val dimensions = image ?: invalidPreview()
    if (canvas != null && canvas != dimensions || dimensions.first !in 1..1600 || dimensions.second !in 1..1600) invalidPreview()
    return dimensions
}
