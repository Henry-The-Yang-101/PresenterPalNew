package com.presenterpal.connection

import kotlinx.serialization.Serializable

const val MAX_NOTES_CHARACTERS = 5_000

@Serializable
data class SlideNotes(val slideId: String, val text: String = "")

// The desktop replaces the whole deck's notes at once. Text is small enough that,
// unlike previews, there is no request/receipt handshake.
@Serializable
data class NotesUpdate(val deckId: String, val notes: List<SlideNotes>) {
    fun validate(): NotesUpdate {
        if (!validPresentationId(deckId) || notes.size !in 1..MAX_DECK_SLIDES ||
            notes.map { it.slideId }.toSet().size != notes.size ||
            notes.any { !validPresentationId(it.slideId) || it.text.length > MAX_NOTES_CHARACTERS }) {
            throw ConnectionFailure(400, "invalid_message", "Invalid speaker notes")
        }
        return this
    }
    fun event(sessionId: String) = EventPayload(sessionId = sessionId, deckId = deckId, notes = notes)
}
