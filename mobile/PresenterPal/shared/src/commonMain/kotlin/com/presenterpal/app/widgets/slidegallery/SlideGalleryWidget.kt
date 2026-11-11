package com.presenterpal.app.widgets.slidegallery

import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import com.presenterpal.app.widgets.core.LocalSlideControls
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.Lucide
import com.presenterpal.app.previews.LocalSlidePreviews
import com.presenterpal.app.previews.SlidePreviewCard
import com.presenterpal.app.ui.GlassInk
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.WidgetSize

object SlideGalleryWidget : PresenterWidget {
    override val id = "slide-gallery"
    override val displayName = "Slide Gallery"
    override val icon = Lucide.LayoutGrid
    override val accent = GlassInk

    @Composable
    override fun Content(size: WidgetSize, modifier: Modifier) {
        val previews = LocalSlidePreviews.current
        val controls = LocalSlideControls.current
        val deckId = previews.deck.deckId
        val canJump = controls.enabled && previews.presenting && deckId != null
        Column(modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(previews.cacheLabel, color = GlassInk, fontSize = 12.sp)
            if (previews.deck.slides.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("Open a deck in Google Slides to load previews.", color = GlassInk, fontSize = 13.sp)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(previews.deck.slides, key = { _, slide -> slide.slideId }) { index, slide ->
                        Column(Modifier.clickable(enabled = canJump, role = Role.Button, onClickLabel = "Go to slide ${index + 1}") {
                            deckId?.let { controls.jump(it, slide.slideId) }
                        }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            SlidePreviewCard(slide, Modifier.fillMaxWidth().aspectRatio(slide.aspectRatio),
                                description = "Slide ${index + 1}", selected = slide.slideId == previews.currentSlideId)
                            Text("${index + 1}", color = GlassInk, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}
