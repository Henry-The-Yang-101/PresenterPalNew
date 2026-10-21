package com.presenterpal.app.notes

import com.presenterpal.app.previews.ObservedSlide
import kotlin.test.*

class SpeakerNotesTest {
    private val deck = DeckNotes("deck", listOf(SlideNotes("s1", "Open with the demo"), SlideNotes("s2")))

    @Test
    fun `current notes follow the observed slide of the same deck`() {
        assertNull(SpeakerNotes(DeckNotes(), true, ObservedSlide("deck", "s1")).current) // Notes have not arrived yet.
        val first = SpeakerNotes(deck, true, ObservedSlide("deck", "s1"))
        assertEquals("Open with the demo", first.current?.text)
        assertEquals(1, first.slideNumber)
        val second = SpeakerNotes(deck, true, ObservedSlide("deck", "s2"))
        assertEquals("", second.current?.text)
        assertEquals(2, second.slideNumber)
        assertNull(SpeakerNotes(deck, true, ObservedSlide("other-deck", "s1")).current)
        assertNull(SpeakerNotes(deck, true, ObservedSlide("deck", "unsynced")).current)
    }

    @Test
    fun `no notes are shown outside a slideshow`() {
        assertNull(SpeakerNotes(deck, false, ObservedSlide("deck", "s1")).current)
        assertNull(SpeakerNotes(deck, true, null).slideNumber)
    }
}
