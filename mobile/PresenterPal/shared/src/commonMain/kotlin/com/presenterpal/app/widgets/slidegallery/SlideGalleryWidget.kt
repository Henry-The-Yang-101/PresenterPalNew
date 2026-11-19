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
import androidx.compose.runtime.*
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import com.presenterpal.app.previews.rememberSlideFollowing
import com.presenterpal.app.previews.FollowSlideButton
import com.presenterpal.app.ui.LocalReducedMotion
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.Lucide
import com.presenterpal.app.previews.LocalSlidePreviews
import com.presenterpal.app.previews.SlidePreviewCard
import com.presenterpal.app.ui.PresenterInk
import com.presenterpal.app.ui.PresenterAccent
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.WidgetSize

object SlideGalleryWidget : PresenterWidget {
    override val id = "slide-gallery"
    override val displayName = "Slide Gallery"
    override val icon = Lucide.LayoutGrid
    override val accent = PresenterAccent

    @Composable
    override fun Content(size: WidgetSize, modifier: Modifier) {
        val previews = LocalSlidePreviews.current
        val controls = LocalSlideControls.current
        val deckId = previews.deck.deckId
        val canJump = controls.enabled && previews.presenting && !previews.interrupted && deckId != null
        val grid = remember(deckId) { LazyGridState() }
        val currentIndex = previews.deck.slides.indexOfFirst { it.slideId == previews.currentSlideId }
        val reducedMotion = LocalReducedMotion.current
        val following = rememberSlideFollowing(deckId, currentIndex, previews.currentSlideId, grid.interactionSource,
            isVisible = { grid.layoutInfo.let { layout -> layout.visibleItemsInfo.any {
                it.index == currentIndex && it.offset.y >= layout.viewportStartOffset &&
                    it.offset.y + it.size.height <= layout.viewportEndOffset
            } } },
            scrollToCurrent = { if (reducedMotion) grid.scrollToItem(currentIndex) else grid.animateScrollToItem(currentIndex) })
        Column(modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(previews.cacheLabel.ifEmpty { "${previews.deck.slides.size} slides" }, Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                FollowSlideButton(following, currentIndex)
            }
            if (previews.deck.slides.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("Open a deck in Google Slides to load previews.", color = PresenterInk, fontSize = 13.sp)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    state = grid,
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
                                description = "Slide ${index + 1}", selected = slide.slideId == previews.currentSlideId, pending = slide.slideId == controls.pendingSlideId)
                            Text("${index + 1}", color = PresenterInk, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}
