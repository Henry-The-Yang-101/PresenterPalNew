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
    fun `before a slideshow notes are browsed on the phone from the first slide`() {
        val first = SpeakerNotes(deck, false, ObservedSlide("deck", "s2"))
        assertEquals("s1", first.current?.slideId)
        assertFalse(first.canBrowsePrevious)
        assertTrue(first.canBrowseNext)
        val second = first.copy(browsed = first.browse(1))
        assertEquals(2, second.slideNumber)
        assertFalse(second.canBrowseNext)
        assertEquals(1, second.browse(1)) // Stays on the last slide.
        assertEquals(0, second.browse(-1))
        assertEquals("s2", first.copy(browsed = 9).current?.slideId) // A shrunken deck clamps to its last slide.
        assertNull(SpeakerNotes(DeckNotes(), false, null).current)
    }

    @Test
    fun `during a slideshow the desktop's slide wins over browsing`() {
        val presenting = SpeakerNotes(deck, true, ObservedSlide("deck", "s2"), browsed = 0)
        assertEquals("s2", presenting.current?.slideId)
        assertFalse(presenting.canBrowsePrevious || presenting.canBrowseNext)
        assertNull(SpeakerNotes(deck, true, null).slideNumber) // Presenting, but no slide observed yet.
    }
}
