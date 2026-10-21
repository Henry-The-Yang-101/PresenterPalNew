package com.presenterpal.app.notes

import androidx.compose.runtime.staticCompositionLocalOf
import com.presenterpal.app.previews.ObservedSlide
import kotlinx.serialization.Serializable

@Serializable
data class SlideNotes(val slideId: String, val text: String = "")

/** The latest `notes.update`: every slide's notes in saved deck order. */
data class DeckNotes(val deckId: String? = null, val notes: List<SlideNotes> = emptyList())

/** Notes for the slide the desktop is showing, built like [com.presenterpal.app.previews.SlidePreviews]. */
data class SpeakerNotes(
    val deck: DeckNotes = DeckNotes(),
    val presenting: Boolean = false,
    val observed: ObservedSlide? = null,
    val browsed: Int = 0,
) {
    private val index: Int? get() {
        // Before a slideshow the phone browses notes itself, starting at the first slide.
        if (!presenting) return browsed.coerceAtMost(deck.notes.lastIndex).takeIf { it >= 0 }
        val slideId = observed?.takeIf { it.deckId == deck.deckId }?.slideId ?: return null
        return deck.notes.indexOfFirst { it.slideId == slideId }.takeIf { it >= 0 }
    }

    val current: SlideNotes? get() = index?.let(deck.notes::get)

    /** Position in the saved deck, which counts skipped slides. */
    val slideNumber: Int? get() = index?.plus(1)

    val canBrowsePrevious: Boolean get() = !presenting && (index ?: 0) > 0
    val canBrowseNext: Boolean get() = !presenting && index?.let { it < deck.notes.lastIndex } == true

    /** The [browsed] value [step] slides away from the one shown, kept within the deck. */
    fun browse(step: Int): Int = ((index ?: 0) + step).coerceIn(0, maxOf(0, deck.notes.lastIndex))
}

val LocalSpeakerNotes = staticCompositionLocalOf { SpeakerNotes() }
