package com.presenterpal.app.widgets.currentslide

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Presentation
import com.presenterpal.app.previews.LocalSlidePreviews
import com.presenterpal.app.previews.SlidePreview
import com.presenterpal.app.previews.SlidePreviewCard
import com.presenterpal.app.ui.GlassInk
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.WidgetSize

object CurrentSlideWidget : PresenterWidget {
    override val id = "current-slide"
    override val displayName = "Current Slide"
    override val icon = Lucide.Presentation
    // AccentBlue is too dark to read as an icon on the picker's dark dialog.
    override val accent = Color(0xFF8C8CFF)

    @Composable
    override fun Content(size: WidgetSize, modifier: Modifier) {
        val previews = LocalSlidePreviews.current
        val current = previews.current
        val number = current?.let { previews.deck.slides.indexOf(it) + 1 }
        Column(modifier.fillMaxSize().padding(if (size == WidgetSize.QUARTER) 4.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(previews.currentLabel + (number?.let { " · $it" } ?: ""), color = GlassInk, fontSize = 13.sp)
            FittedSlide(current, Modifier.weight(1f).fillMaxWidth(), rotated = size == WidgetSize.FULL,
                emptyLabel = if (previews.deck.slides.isEmpty()) "Waiting for slide previews"
                    else if (current == null) previews.currentLabel else "Waiting for preview")
            if (size == WidgetSize.HALF && previews.deck.slides.isNotEmpty()) {
                LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(previews.deck.slides, key = { _, slide -> slide.slideId }) { index, slide ->
                        SlidePreviewCard(slide, Modifier.width(96.dp).height(54.dp),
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
