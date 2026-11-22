package com.presenterpal.app.previews

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Encoded, validated bytes are shared by hash; widgets decode only visible images. */
class SlidePreviewImage internal constructor(
    val contentHash: String,
    internal val bytes: ByteArray,
)

data class SlidePreview(
    val slideId: String,
    val width: Int,
    val height: Int,
    val image: SlidePreviewImage? = null,
    val isSkipped: Boolean = false,
) {
    val aspectRatio: Float get() = if (width > 0 && height > 0) width.toFloat() / height else 16f / 9f
}

data class SlidePreviewDeck(val deckId: String? = null, val slides: List<SlidePreview> = emptyList()) {
    val readyCount: Int get() = slides.count { it.image != null }
}

data class ObservedSlide(
    val deckId: String,
    val slideId: String?,
    val nextSlideId: String? = null,
)

data class SlidePreviews(
    val deck: SlidePreviewDeck = SlidePreviewDeck(),
    val presenting: Boolean = false,
    val observed: ObservedSlide? = null,
    val interrupted: Boolean = false,
) {
    val currentSlideId: String? get() = observed?.takeIf { it.deckId == deck.deckId }?.slideId

    val current: SlidePreview? get() {
        if (!presenting) return deck.slides.firstOrNull()
        val id = currentSlideId ?: return null
        return deck.slides.firstOrNull { it.slideId == id }
    }

    val currentLabel: String get() {
        if (!presenting) return "First slide"
        if (currentSlideId == null || deck.slides.none { it.slideId == currentSlideId }) return "Waiting for current slide"
        return if (interrupted) "Last shown slide" else "Current slide"
    }

    val next: SlidePreview? get() {
        // Before a slideshow, show an explicitly labelled first-slide preview for cache testing.
        if (!presenting) return deck.slides.firstOrNull()
        val current = observed?.takeIf { it.deckId == deck.deckId } ?: return null
        current.nextSlideId?.let { nextId -> return deck.slides.firstOrNull { it.slideId == nextId } }
        val index = deck.slides.indexOfFirst { it.slideId == current.slideId }
        return if (index >= 0) deck.slides.drop(index + 1).firstOrNull { !it.isSkipped } else null
    }

    val nextLabel: String get() {
        if (!presenting) return "First slide"
        if (currentSlideId == null || deck.slides.none { it.slideId == currentSlideId }) return "Waiting for current slide"
        if (observed?.nextSlideId != null && next == null) return "Waiting for next slide"
        return if (next == null) "End of presentation" else "Next slide"
    }

    val cacheLabel: String get() = when {
        deck.slides.isEmpty() -> "Waiting for slides"
        presenting && deck.readyCount == 0 -> ""
        deck.readyCount < deck.slides.size -> "Loading slides · ${deck.readyCount} of ${deck.slides.size}"
        else -> ""
    }
}

internal val emptySlidePreviewDeck: StateFlow<SlidePreviewDeck> = MutableStateFlow(SlidePreviewDeck())
val LocalSlidePreviews = staticCompositionLocalOf { SlidePreviews() }
