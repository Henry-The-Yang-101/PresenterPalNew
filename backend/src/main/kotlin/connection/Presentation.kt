package com.presenterpal.connection

import kotlinx.serialization.Serializable
import java.nio.ByteBuffer
import java.security.MessageDigest

const val MAX_PREVIEW_BYTES = 524_288
const val MAX_SESSION_PREVIEW_BYTES = 8 * 1024 * 1024
const val MAX_TOTAL_PREVIEW_BYTES = 32 * 1024 * 1024

@Serializable
data class PresentationState(
    val instanceId: String, val seq: Long, val mode: String, val deckId: String,
    val slideId: String? = null, val slideNumber: Int? = null, val slideCount: Int? = null,
) {
    fun validate(): PresentationState {
        if (!validPresentationId(instanceId) || !validPresentationId(deckId) || seq !in 1..9_007_199_254_740_991L ||
            mode !in setOf("presenting", "idle") || (slideId != null && !validPresentationId(slideId)) ||
            (slideNumber != null && slideNumber !in 1..100_000) || (slideCount != null && slideCount !in 1..100_000) ||
            (slideNumber != null && slideCount != null && slideNumber > slideCount) ||
            (mode == "idle" && (slideId != null || slideNumber != null || slideCount != null))) {
            throw ConnectionFailure(400, "invalid_message", "Invalid presentation state")
        }
        return this
    }
    fun event(sessionId: String) = EventPayload(sessionId = sessionId, instanceId = instanceId,
        seq = seq, mode = mode, deckId = deckId, slideId = slideId, slideNumber = slideNumber, slideCount = slideCount)
}

fun validPresentationId(value: String) = value.matches(Regex("[A-Za-z0-9_.-]{1,160}"))

@Serializable
data class PreviewMetadata(
    val instanceId: String, val slideId: String, val previewId: String,
    val contentHash: String, val width: Int, val height: Int, val downloadPath: String,
) {
    fun event(sessionId: String) = EventPayload(sessionId = sessionId, instanceId = instanceId,
        slideId = slideId, previewId = previewId, contentHash = contentHash,
        width = width, height = height, downloadPath = downloadPath)
}
data class StoredPreview(val metadata: PreviewMetadata, val bytes: ByteArray)

fun previewMetadata(sessionId: String, instanceId: String, slideId: String, bytes: ByteArray): PreviewMetadata {
    // PNG only: no SVG scripts or external assets are served to the phone.
    val signature = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
    if (bytes.size !in 33..MAX_PREVIEW_BYTES || !bytes.copyOfRange(0, 8).contentEquals(signature) ||
        ByteBuffer.wrap(bytes, 8, 4).int != 13 || String(bytes, 12, 4, Charsets.US_ASCII) != "IHDR") {
        throw ConnectionFailure(400, "invalid_preview", "Expected a bounded PNG image")
    }
    val width = ByteBuffer.wrap(bytes, 16, 4).int
    val height = ByteBuffer.wrap(bytes, 20, 4).int
    if (width !in 1..1600 || height !in 1..1600) throw ConnectionFailure(400, "invalid_preview", "Invalid image dimensions")
    val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    val previewId = MessageDigest.getInstance("SHA-256").digest("$instanceId:$slideId:$hash".toByteArray()).joinToString("") { "%02x".format(it) }
    return PreviewMetadata(instanceId, slideId, previewId, hash, width, height, "/v1/previews/$sessionId/$previewId")
}
