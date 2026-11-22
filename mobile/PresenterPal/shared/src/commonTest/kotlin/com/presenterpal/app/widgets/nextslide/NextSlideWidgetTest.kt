
package com.presenterpal.app.widgets.nextslide

import com.presenterpal.app.previews.ObservedSlide
import com.presenterpal.app.previews.SlidePreview
import com.presenterpal.app.previews.SlidePreviewDeck
import com.presenterpal.app.previews.SlidePreviews
import com.presenterpal.app.widgets.core.WidgetSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NextSlideWidgetTest {

    private val slides = listOf(
        SlidePreview("slide1", 1920, 1080),
        SlidePreview("slide2", 1920, 1080),
        SlidePreview("slide3", 1920, 1080),
        SlidePreview("slide4", 1920, 1080)
    )

    private fun createPreviews(
        slides: List<SlidePreview> = this.slides,
        presenting: Boolean = true,
        currentId: String? = "slide1",
        nextId: String? = null,
        deckId: String = "deck1",
        observedDeckId: String = "deck1"
    ): SlidePreviews {
        return SlidePreviews(
            deck = SlidePreviewDeck(deckId, slides),
            presenting = presenting,
            observed = ObservedSlide(
                observedDeckId,
                currentId,
                nextId
            )
        )
    }

    @Test
    fun widgetIdIsCorrect() {
        assertEquals("next-slide", NextSlideWidget.id)
    }

    @Test
    fun widgetDisplayNameIsCorrect() {
        assertEquals("Next Slide", NextSlideWidget.displayName)
    }

    @Test
    fun widgetSupportsAllSizes() {
        assertEquals(
            WidgetSize.entries.toSet(),
            NextSlideWidget.supportedSizes
        )
    }

    @Test
    fun beforePresentationShowsFirstSlide() {
        val previews = createPreviews(presenting = false)

        assertEquals("slide1", previews.next?.slideId)
        assertEquals("First slide", previews.nextLabel)
    }

    @Test
    fun beforePresentationCurrentIsFirstSlide() {
        val previews = createPreviews(presenting = false)

        assertEquals("slide1", previews.current?.slideId)
        assertEquals("First slide", previews.currentLabel)
    }

    @Test
    fun firstSlideShowsSecondSlideAsNext() {
        val previews = createPreviews(currentId = "slide1")

        assertEquals("slide2", previews.next?.slideId)
    }

    @Test
    fun middleSlideShowsFollowingSlide() {
        val previews = createPreviews(currentId = "slide2")

        assertEquals("slide3", previews.next?.slideId)
    }

    @Test
    fun lastSlideHasNoNextSlide() {
        val previews = createPreviews(currentId = "slide4")

        assertNull(previews.next)
        assertEquals("End of presentation", previews.nextLabel)
    }

    @Test
    fun currentSlideMatchesObservedSlide() {
        val previews = createPreviews(currentId = "slide3")

        assertEquals("slide3", previews.current?.slideId)
        assertEquals("slide3", previews.currentSlideId)
        assertEquals("Current slide", previews.currentLabel)
    }

    @Test
    fun emptyDeckHasNoCurrentOrNextSlide() {
        val previews = createPreviews(slides = emptyList())

        assertNull(previews.current)
        assertNull(previews.next)
        assertEquals(
            "Waiting for slides",
            previews.cacheLabel
        )
    }

    @Test
    fun singleSlideHasNoFollowingSlide() {
        val previews = createPreviews(
            slides = slides.take(1)
        )

        assertEquals("slide1", previews.current?.slideId)
        assertNull(previews.next)
        assertEquals("End of presentation", previews.nextLabel)
    }

    @Test
    fun skippedSlideIsIgnoredWhenFindingNextSlide() {
        val modifiedSlides = listOf(
            slides[0],
            slides[1].copy(isSkipped = true),
            slides[2],
            slides[3]
        )

        val previews = createPreviews(slides = modifiedSlides)

        assertEquals("slide3", previews.next?.slideId)
    }

    @Test
    fun multipleSkippedSlidesAreIgnored() {
        val modifiedSlides = listOf(
            slides[0],
            slides[1].copy(isSkipped = true),
            slides[2].copy(isSkipped = true),
            slides[3]
        )

        val previews = createPreviews(slides = modifiedSlides)

        assertEquals("slide4", previews.next?.slideId)
    }

    @Test
    fun noNextSlideWhenAllRemainingSlidesAreSkipped() {
        val modifiedSlides = listOf(
            slides[0],
            slides[1].copy(isSkipped = true),
            slides[2].copy(isSkipped = true),
            slides[3].copy(isSkipped = true)
        )

        val previews = createPreviews(slides = modifiedSlides)

        assertNull(previews.next)
        assertEquals("End of presentation", previews.nextLabel)
    }

    @Test
    fun explicitNextSlideOverridesNormalOrder() {
        val previews = createPreviews(
            currentId = "slide1",
            nextId = "slide4"
        )

        assertEquals("slide4", previews.next?.slideId)
    }

    @Test
    fun explicitNextSlideCanBeSkipped() {
        val modifiedSlides = listOf(
            slides[0],
            slides[1].copy(isSkipped = true),
            slides[2],
            slides[3]
        )

        val previews = createPreviews(
            slides = modifiedSlides,
            nextId = "slide2"
        )

        assertEquals("slide2", previews.next?.slideId)
    }

    @Test
    fun unknownExplicitNextSlideShowsWaitingState() {
        val previews = createPreviews(nextId = "missing")

        assertNull(previews.next)
        assertEquals("Waiting for next slide", previews.nextLabel)
    }

    @Test
    fun unknownCurrentSlideIsHandledSafely() {
        val previews = createPreviews(currentId = "missing")

        assertNull(previews.current)
        assertNull(previews.next)
        assertEquals(
            "Waiting for current slide",
            previews.currentLabel
        )
        assertEquals(
            "Waiting for current slide",
            previews.nextLabel
        )
    }

    @Test
    fun nullCurrentSlideIsHandledSafely() {
        val previews = createPreviews(currentId = null)

        assertNull(previews.currentSlideId)
        assertNull(previews.current)
        assertNull(previews.next)
        assertEquals(
            "Waiting for current slide",
            previews.nextLabel
        )
    }

    @Test
    fun mismatchedDeckIdIgnoresObservedSlide() {
        val previews = createPreviews(
            deckId = "deck1",
            observedDeckId = "deck2"
        )

        assertNull(previews.currentSlideId)
        assertNull(previews.current)
        assertNull(previews.next)
        assertEquals(
            "Waiting for current slide",
            previews.nextLabel
        )
    }

    @Test
    fun slideAspectRatioIsCalculatedCorrectly() {
        val widescreen = SlidePreview("wide", 1920, 1080)
        val standard = SlidePreview("standard", 800, 600)
        val square = SlidePreview("square", 500, 500)

        assertEquals(16f / 9f, widescreen.aspectRatio)
        assertEquals(4f / 3f, standard.aspectRatio)
        assertEquals(1f, square.aspectRatio)
    }

    @Test
    fun invalidDimensionsUseDefaultAspectRatio() {
        val zeroWidth = SlidePreview("a", 0, 1080)
        val zeroHeight = SlidePreview("b", 1920, 0)
        val negativeWidth = SlidePreview("c", -100, 100)
        val negativeHeight = SlidePreview("d", 100, -100)

        assertEquals(16f / 9f, zeroWidth.aspectRatio)
        assertEquals(16f / 9f, zeroHeight.aspectRatio)
        assertEquals(16f / 9f, negativeWidth.aspectRatio)
        assertEquals(16f / 9f, negativeHeight.aspectRatio)
    }

    @Test
    fun previewCacheCountAndLabelAreCorrect() {
        val deck = SlidePreviewDeck("deck1", slides)
        val previews = createPreviews()

        assertEquals(0, deck.readyCount)
        assertEquals(4, deck.slides.size)
        assertEquals("", previews.cacheLabel)
        assertEquals("Loading slides · 0 of 4", previews.copy(presenting = false).cacheLabel)
        assertTrue(deck.slides.none { it.image != null })
        assertFalse(deck.slides.isEmpty())
    }
}
