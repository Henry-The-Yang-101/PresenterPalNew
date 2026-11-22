package com.presenterpal.app.previews

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SlidePreviewsTest {
    private val deck = SlidePreviewDeck("deck", listOf("a", "b", "c").map { SlidePreview(it, 800, 450) })

    @Test
    fun emptyDeckHasNoCurrentOrNextSlide() {
        val previews = SlidePreviews(SlidePreviewDeck("deck"), true, ObservedSlide("deck", "a"))
        assertNull(previews.current)
        assertNull(previews.next)
        assertEquals("Waiting for slides", previews.cacheLabel)
    }

    @Test
    fun singleSlideHasNoFollowingSlide() {
        val previews = SlidePreviews(deck.copy(slides = deck.slides.take(1)), true, ObservedSlide("deck", "a"))
        assertEquals("a", previews.current?.slideId)
        assertNull(previews.next)
        assertEquals("End of presentation", previews.nextLabel)
    }

    @Test
    fun explicitNextSlideCanBeSkipped() {
        val skipped = deck.copy(slides = deck.slides.map { it.copy(isSkipped = it.slideId == "b") })
        val previews = SlidePreviews(skipped, true, ObservedSlide("deck", "a", "b"))
        assertEquals("b", previews.next?.slideId)
    }

    @Test
    fun slideAspectRatioUsesValidDimensions() {
        for ((width, height, ratio) in listOf(
            Triple(1920, 1080, 16f / 9f), Triple(800, 600, 4f / 3f), Triple(500, 500, 1f),
        )) {
            assertEquals(ratio, SlidePreview("slide", width, height).aspectRatio)
        }
    }

    @Test
    fun invalidDimensionsUseDefaultAspectRatio() {
        for ((width, height) in listOf(0 to 1080, 1920 to 0, -100 to 100, 100 to -100)) {
            assertEquals(16f / 9f, SlidePreview("slide", width, height).aspectRatio)
        }
    }

    @Test
    fun presentingWithoutImagesStillFollowsSlidesWithoutAnEndlessLoadingLabel() {
        val metadata = deck.copy(slides = deck.slides.map { it.copy(width = 0, height = 0) })
        val previews = SlidePreviews(metadata, true, ObservedSlide("deck", "a", "c"))
        assertEquals("a", previews.current?.slideId)
        assertEquals("c", previews.next?.slideId)
        assertNull(previews.current?.image)
        assertNull(previews.next?.image)
        assertEquals(16f / 9f, previews.current?.aspectRatio)
        assertEquals("", previews.cacheLabel)
        assertEquals("Loading slides · 0 of 3", previews.copy(presenting = false).cacheLabel)
    }

    @Test
    fun nextPreviewSkipsConsecutiveSlidesAndTrailingSkippedSlidesEndThePresentation() {
        val slides = listOf("a", "b", "c", "d", "e").map { SlidePreview(it, 800, 450, isSkipped = it in listOf("b", "c", "e")) }
        val previews = SlidePreviews(SlidePreviewDeck("deck", slides), true, ObservedSlide("deck", "a"))
        assertEquals("d", previews.next?.slideId)
        assertEquals("End of presentation", previews.copy(observed = ObservedSlide("deck", "d")).nextLabel)
        assertNull(previews.copy(observed = ObservedSlide("deck", "d")).next)
        // Direct selection still shows skipped content and resumes the normal order.
        val selectedSkipped = previews.copy(observed = ObservedSlide("deck", "b"))
        assertEquals("b", selectedSkipped.current?.slideId)
        assertEquals("d", selectedSkipped.next?.slideId)
        assertEquals(5, previews.deck.slides.size)
        assertEquals(4, previews.deck.slides.indexOf(previews.next) + 1)
        val allSkipped = previews.copy(deck = previews.deck.copy(slides = slides.map { it.copy(isSkipped = true) }))
        assertNull(allSkipped.next)
    }

    @Test
    fun nextPreviewRecomputesWhenSkipFlagsOrDeckOrderChange() {
        val previews = SlidePreviews(deck, true, ObservedSlide("deck", "a"))
        val skipped = previews.copy(deck = deck.copy(slides = deck.slides.map { it.copy(isSkipped = it.slideId == "b") }))
        assertEquals("c", skipped.next?.slideId)
        assertEquals("b", skipped.copy(deck = deck).next?.slideId)
        val reordered = skipped.copy(deck = skipped.deck.copy(slides = skipped.deck.slides.reversed()), observed = ObservedSlide("deck", "c"))
        assertEquals("a", reordered.next?.slideId)
    }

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
        assertEquals("b", presenting.currentSlideId)
        assertEquals("b", presenting.current?.slideId)
        assertEquals("Current slide", presenting.currentLabel)

        for (observation in listOf(null, ObservedSlide("deck", null))) {
            val waiting = SlidePreviews(deck, true, observation)
            assertNull(waiting.currentSlideId)
            assertNull(waiting.current)
            assertNull(waiting.next)
            assertEquals("Waiting for current slide", waiting.currentLabel)
            assertEquals("Waiting for current slide", waiting.nextLabel)
        }

        val missing = SlidePreviews(deck, true, ObservedSlide("deck", "deleted"))
        assertNull(missing.current)
        assertEquals("Waiting for current slide", missing.currentLabel)

        val wrongDeck = SlidePreviews(deck, true, ObservedSlide("other-deck", "b"))
        assertNull(wrongDeck.currentSlideId)
        assertNull(wrongDeck.current)
        assertEquals("Waiting for current slide", wrongDeck.currentLabel)
    }
}
