package com.presenterpal.app.widgets.nextslide

import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import com.presenterpal.app.widgets.core.LocalSlideControls
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.SkipForward
import com.presenterpal.app.previews.LocalSlidePreviews
import com.presenterpal.app.previews.SlidePreview
import com.presenterpal.app.previews.SlidePreviewCard
import com.presenterpal.app.ui.AccentGreen
import com.presenterpal.app.ui.GlassInk
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.WidgetSize

object NextSlideWidget : PresenterWidget {
    override val id = "next-slide"
    override val displayName = "Next Slide"
    override val icon = Lucide.SkipForward
    override val accent = AccentGreen

    @Composable
    override fun Content(size: WidgetSize, modifier: Modifier) {
        val previews = LocalSlidePreviews.current
        val controls = LocalSlideControls.current
        val deckId = previews.deck.deckId
        val canJump = controls.enabled && previews.presenting && deckId != null
        val next = previews.next
        val number = next?.let { previews.deck.slides.indexOf(it) + 1 }
        Column(modifier.fillMaxSize().padding(if (size == WidgetSize.QUARTER) 4.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(previews.nextLabel + (number?.let { " · $it" } ?: ""), color = GlassInk, fontSize = 13.sp)
            FittedSlide(next, Modifier.weight(1f).fillMaxWidth(), rotated = size == WidgetSize.FULL,
                emptyLabel = if (previews.deck.slides.isEmpty()) "Waiting for slide previews"
                    else if (next == null) previews.nextLabel else "Waiting for preview")
            if (size == WidgetSize.HALF && previews.deck.slides.isNotEmpty()) {
                LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(previews.deck.slides, key = { _, slide -> slide.slideId }) { index, slide ->
                        SlidePreviewCard(slide, Modifier.width(96.dp).height(54.dp)
                            .clickable(enabled = canJump, role = Role.Button, onClickLabel = "Go to slide ${index + 1}") {
                                deckId?.let { controls.jump(it, slide.slideId) }
                            },
                            description = "Slide ${index + 1}", selected = slide.slideId == previews.currentSlideId)
                    }
                }
            }
            if (size != WidgetSize.QUARTER) Text(previews.cacheLabel, color = GlassInk, fontSize = 11.sp)
        }
    }
}

@Composable
private fun FittedSlide(slide: SlidePreview?, modifier: Modifier, rotated: Boolean, emptyLabel: String) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        // Preserve the prototype's rotated full-size preview, respecting each deck's aspect ratio.
        val availableWidth = if (rotated) maxHeight else maxWidth
        val availableHeight = if (rotated) maxWidth else maxHeight
        val ratio = slide?.aspectRatio ?: (16f / 9f)
        val width = minOf(availableWidth, availableHeight * ratio)
        val height = width / ratio
        Box(Modifier.requiredWidth(width).requiredHeight(height).rotate(if (rotated) 90f else 0f)) {
            SlidePreviewCard(slide, Modifier.fillMaxSize(), emptyLabel = emptyLabel)
        }
    }
}
