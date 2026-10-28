package com.presenterpal.app.previews

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SlidePreviewsTest {
    private val deck = SlidePreviewDeck("deck", listOf("a", "b", "c").map { SlidePreview(it, 800, 450) })

    @Test
    fun firstSlideIsLabelledBeforePresentingAndDoesNotInventAnActiveSlide() {
        val previews = SlidePreviews(deck)
        assertEquals("a", previews.next?.slideId)
        assertEquals("First slide", previews.nextLabel)
        assertNull(previews.currentSlideId)
        assertNull(previews.copy(presenting = true).next)
        assertEquals("Waiting for current slide", previews.copy(presenting = true).nextLabel)
    }

    @Test
    fun nextSlideFollowsObservedIdAndReplacementOrder() {
        val previews = SlidePreviews(deck, true, ObservedSlide("deck", "b"))
        assertEquals("c", previews.next?.slideId)
        val reordered = previews.copy(deck = deck.copy(slides = deck.slides.reversed()))
        assertEquals("a", reordered.next?.slideId)
        assertEquals("Next slide", reordered.nextLabel)
        assertNull(previews.copy(observed = ObservedSlide("other-deck", "b")).next)
        assertNull(previews.copy(observed = ObservedSlide("deck", "deleted")).next)
    }

    @Test
    fun explicitNextIdWinsAndEndOfDeckHasNoPreview() {
        assertEquals("c", SlidePreviews(deck, true, ObservedSlide("deck", "a", "c")).next?.slideId)
        val last = SlidePreviews(deck, true, ObservedSlide("deck", "c"))
        assertNull(last.next)
        assertEquals("End of presentation", last.nextLabel)
        val missingNext = last.copy(observed = ObservedSlide("deck", "a", "missing"))
        assertNull(missingNext.next)
        assertEquals("Waiting for next slide", missingNext.nextLabel)
    }

    @Test
    fun currentSlideFollowsObservedIdAndHandlesUnobservedOrMissing() {
        val unpresented = SlidePreviews(deck)
        assertEquals("a", unpresented.current?.slideId)
        assertEquals("First slide", unpresented.currentLabel)

        val presenting = SlidePreviews(deck, true, ObservedSlide("deck", "b"))
        assertEquals("b", presenting.current?.slideId)
        assertEquals("Current slide", presenting.currentLabel)

        val waiting = SlidePreviews(deck, true, null)
        assertNull(waiting.current)
        assertEquals("Waiting for current slide", waiting.currentLabel)

        val missing = SlidePreviews(deck, true, ObservedSlide("deck", "deleted"))
        assertNull(missing.current)
        assertEquals("Waiting for current slide", missing.currentLabel)

        val wrongDeck = SlidePreviews(deck, true, ObservedSlide("other-deck", "b"))
        assertNull(wrongDeck.current)
        assertEquals("Waiting for current slide", wrongDeck.currentLabel)
    }
}
