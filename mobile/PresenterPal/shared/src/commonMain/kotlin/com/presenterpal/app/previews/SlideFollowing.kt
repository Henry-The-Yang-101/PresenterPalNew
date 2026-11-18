package com.presenterpal.app.previews

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import com.presenterpal.app.ui.*
import com.presenterpal.app.widgets.core.LocalSlideControls

@Stable
class SlideFollowing {
    var following by mutableStateOf(true)
        private set
    fun browse() { following = false }
    fun resume() { following = true }
}

/** Only an actual user drag pauses following; programmatic scrolling never disables itself. */
@Composable
internal fun rememberSlideFollowing(deckId: String?, currentIndex: Int, currentId: String?,
    interactionSource: InteractionSource, isVisible: () -> Boolean, scrollToCurrent: suspend () -> Unit): SlideFollowing {
    val following = remember(deckId) { SlideFollowing() }
    LaunchedEffect(following, interactionSource) {
        interactionSource.interactions.collect { if (it is DragInteraction.Start) following.browse() }
    }
    LaunchedEffect(following, following.following, currentId, currentIndex) {
        if (following.following && currentIndex >= 0 && !isVisible()) scrollToCurrent()
    }
    return following
}

@Composable
internal fun FollowSlideButton(following: SlideFollowing, currentIndex: Int) {
    if (!following.following && currentIndex >= 0) {
        PresenterTextButton(onClick = following::resume, contentPadding = PaddingValues(horizontal = 8.dp)) {
            Icon(Lucide.LocateFixed, null, Modifier.size(16.dp))
            Spacer(Modifier.width(5.dp))
            Text("Current slide", style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** Both current and next-slide widgets use the same navigation and following behavior. */
@Composable
fun SlideFilmstrip(previews: SlidePreviews, modifier: Modifier = Modifier) {
    val controls = LocalSlideControls.current
    val list = remember(previews.deck.deckId) { LazyListState() }
    val currentIndex = previews.deck.slides.indexOfFirst { it.slideId == previews.currentSlideId }
    val reducedMotion = LocalReducedMotion.current
    val following = rememberSlideFollowing(previews.deck.deckId, currentIndex, previews.currentSlideId,
        list.interactionSource,
        isVisible = { list.layoutInfo.let { layout -> layout.visibleItemsInfo.any {
            it.index == currentIndex && it.offset >= layout.viewportStartOffset &&
                it.offset + it.size <= layout.viewportEndOffset
        } } },
        scrollToCurrent = { if (reducedMotion) list.scrollToItem(currentIndex) else list.animateScrollToItem(currentIndex) })
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${previews.deck.slides.size} slides", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            FollowSlideButton(following, currentIndex)
        }
        LazyRow(state = list, modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(previews.deck.slides, key = { _, slide -> slide.slideId }) { index, slide ->
                SlidePreviewCard(slide, Modifier.width(96.dp).height(54.dp)
                    .clickable(enabled = controls.enabled && previews.presenting && !previews.interrupted && previews.deck.deckId != null,
                        role = Role.Button, onClickLabel = "Go to slide ${index + 1}") {
                        previews.deck.deckId?.let { controls.jump(it, slide.slideId) }
                    }, description = "Slide ${index + 1}", selected = slide.slideId == previews.currentSlideId,
                    pending = slide.slideId == controls.pendingSlideId)
            }
        }
    }
}
