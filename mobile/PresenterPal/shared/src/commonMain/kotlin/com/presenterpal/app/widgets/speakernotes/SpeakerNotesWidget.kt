package com.presenterpal.app.widgets.speakernotes

import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import com.presenterpal.app.ui.*
import com.presenterpal.app.widgets.core.LocalPresentationInteraction
import androidx.compose.material3.Icon
import com.composables.icons.lucide.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.StickyNote
import com.presenterpal.app.notes.LocalSpeakerNotes
import com.presenterpal.app.settings.LocalSettings
import com.presenterpal.app.settings.MaxSpeakerNotesScale
import com.presenterpal.app.settings.MinSpeakerNotesScale
import com.presenterpal.app.ui.AccentYellow
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.WidgetSize
import com.presenterpal.app.widgets.core.LocalSlideControls

object SpeakerNotesWidget : PresenterWidget {
    override val id = "speaker-notes"
    override val displayName = "Speaker Notes"
    override val icon = Lucide.StickyNote
    override val accent = AccentYellow

    @Composable
    override fun Content(size: WidgetSize, modifier: Modifier) {
        val settings = LocalSettings.current
        val fontSizeMultipliers = remember(settings) {
            mutableStateMapOf<WidgetSize, Float>().apply { putAll(settings.current.speakerNotesScale) }
        }
        val fontSizeMultiplier = fontSizeMultipliers[size] ?: 1f
        val controls = LocalSlideControls.current
        val feedback = LocalPresenterFeedback.current
        val interactive = LocalPresentationInteraction.current
        
        val baseFontSize = 18.sp
        val live = LocalSpeakerNotes.current
        var browsed by remember(live.deck.deckId) { mutableIntStateOf(0) }
        // Follow the presented slide, so a brief desktop disconnect keeps showing it instead of slide 1.
        LaunchedEffect(live.presenting, live.slideNumber) {
            if (live.presenting) live.slideNumber?.let { browsed = it - 1 }
        }
        val speakerNotes = live.copy(browsed = browsed)
        val current = speakerNotes.current
        val (currentNotes, isStatus) = when {
            speakerNotes.deck.notes.isEmpty() -> "Waiting for speaker notes from your computer…" to true
            current == null -> "Notes for this slide haven't synced yet." to true
            current.text.isBlank() -> "No speaker notes for this slide." to true
            else -> current.text to false
        }

        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            Text(
                text = currentNotes,
                fontSize = baseFontSize * fontSizeMultiplier,
                lineHeight = (baseFontSize * fontSizeMultiplier) * 1.5f,
                color = if (isStatus) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(remember(current?.slideId) { ScrollState(0) })
                    .pointerInput(size) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                val pointers = event.changes.count { it.pressed }
                                if (pointers >= 2) {
                                    val zoom = event.calculateZoom()
                                    if (zoom != 1f) {
                                        val currentZoom = fontSizeMultipliers[size] ?: 1f
                                        val updated = (currentZoom * zoom).coerceIn(MinSpeakerNotesScale, MaxSpeakerNotesScale)
                                        fontSizeMultipliers[size] = updated
                                        settings.setSpeakerNotesScale(size, updated)
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            }
                        }
                    }
            )
            
            if (size == WidgetSize.FULL || size == WidgetSize.HALF) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val navButtonColors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                        disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    )

                    Button(
                        onClick = if (speakerNotes.presenting) controls.previous else ({ feedback.haptic(HapticCue.Selection); browsed = speakerNotes.browse(-1) }),
                        enabled = interactive && (if (speakerNotes.presenting) controls.enabled else speakerNotes.canBrowsePrevious),
                        colors = navButtonColors, shape = PanelShape,
                        contentPadding = PaddingValues(vertical = 12.dp),
                        modifier = Modifier.width(88.dp).semantics { contentDescription = "Previous slide" }
                    ) {
                        Icon(Lucide.ChevronLeft, null)
                    }

                    Text(
                        text = speakerNotes.slideNumber?.let { "Slide $it" } ?: "Speaker notes",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Button(
                        onClick = if (speakerNotes.presenting) controls.next else ({ feedback.haptic(HapticCue.Selection); browsed = speakerNotes.browse(1) }),
                        enabled = interactive && (if (speakerNotes.presenting) controls.enabled else speakerNotes.canBrowseNext),
                        colors = navButtonColors, shape = PanelShape,
                        contentPadding = PaddingValues(vertical = 12.dp),
                        modifier = Modifier.width(88.dp).semantics { contentDescription = "Next slide" }
                    ) {
                        Icon(Lucide.ChevronRight, null)
                    }
                }
            }
        }
    }
}
