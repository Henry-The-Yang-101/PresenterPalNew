package com.presenterpal.connection

import kotlinx.serialization.Serializable

@Serializable
data class PresentationState(
    val instanceId: String, val seq: Long, val mode: String, val deckId: String,
    val slideId: String? = null, val slideNumber: Int? = null, val slideCount: Int? = null,
    val penSupported: Boolean? = null,
    val penColorSupported: Boolean? = null,
) {
    fun validate(): PresentationState {
        if (!validPresentationId(instanceId) || !validPresentationId(deckId) || seq !in 1..9_007_199_254_740_991L ||
            mode !in setOf("presenting", "idle") || (slideId != null && !validPresentationId(slideId)) ||
            (slideNumber != null && slideNumber !in 1..100_000) || (slideCount != null && slideCount !in 1..100_000) ||
            (slideNumber != null && slideCount != null && slideNumber > slideCount) ||
            (penSupported == true && slideId == null) ||
            (penColorSupported != null && penSupported != true) ||
            (mode == "idle" && (slideId != null || slideNumber != null || slideCount != null || penSupported != null))) {
            throw ConnectionFailure(400, "invalid_message", "Invalid presentation state")
        }
        return this
    }
    fun event(sessionId: String) = EventPayload(sessionId = sessionId, instanceId = instanceId,
        seq = seq, mode = mode, deckId = deckId, slideId = slideId, slideNumber = slideNumber,
        slideCount = slideCount, penSupported = penSupported, penColorSupported = penColorSupported)

    // A lifecycle event and its immediately following state describe the same
    // observation, so they deliberately share instanceId and seq.
    fun lifecycleEvent(sessionId: String) = EventPayload(sessionId = sessionId,
        instanceId = instanceId, seq = seq, deckId = deckId)
}

fun validPresentationId(value: String) = value.matches(Regex("[A-Za-z0-9_.-]{1,160}"))

