package com.presenterpal.app.widgets.speakernotes

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.WidgetSize
import com.presenterpal.app.widgets.core.LocalSlideControls

// TODO: Replace with live presentation state from WebSocket relay
private val dummyNotes = listOf(
    "Welcome everyone! Today we're going to talk about Project Antigravity.\n\nMake sure to emphasize the Q3 metrics.",
    "Slide 2: The architecture.\n\n- Backend: Ktor\n- Frontend: Vanilla JS\n- Mobile: KMP\n\nPause for questions here.",
    "Slide 3: Next steps.\n\nThank everyone for their time. Remind them about the survey."
)

object SpeakerNotesWidget : PresenterWidget {
    override val id = "speaker-notes"
    override val displayName = "Speaker Notes"

    @Composable
    override fun Content(size: WidgetSize, modifier: Modifier) {
        val fontSizeMultipliers = remember { mutableStateMapOf<WidgetSize, Float>() }
        val fontSizeMultiplier = fontSizeMultipliers[size] ?: 1f
        val controls = LocalSlideControls.current
        
        val baseFontSize = 18.sp
        val currentNotes = dummyNotes.first()

        Column(
            modifier = modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFFFFFF).copy(alpha = 0.0706f)) // White at 7.06% opacity
                .padding(16.dp)
        ) {
            Text(
                text = currentNotes,
                fontSize = baseFontSize * fontSizeMultiplier,
                lineHeight = (baseFontSize * fontSizeMultiplier) * 1.5f,
                color = Color(0xFFE0E0E0), // Soft white text for readability
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .pointerInput(size) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                val pointers = event.changes.count { it.pressed }
                                if (pointers >= 2) {
                                    val zoom = event.calculateZoom()
                                    if (zoom != 1f) {
                                        val currentZoom = fontSizeMultipliers[size] ?: 1f
                                        fontSizeMultipliers[size] = (currentZoom * zoom).coerceIn(0.5f, 4f)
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
                        containerColor = Color(0xFF2D2D2D),
                        contentColor = Color.White,
                        disabledContainerColor = Color(0xFF1A1A1A),
                        disabledContentColor = Color.DarkGray
                    )

                    Button(
                        onClick = controls.previous,
                        enabled = controls.enabled,
                        colors = navButtonColors,
                        contentPadding = PaddingValues(vertical = 12.dp),
                        modifier = Modifier.width(88.dp).semantics { contentDescription = "Previous slide" }
                    ) {
                        Text("<", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }

                    Text(
                        text = "Sample notes",
                        color = Color(0xFFE0E0E0),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Button(
                        onClick = controls.next,
                        enabled = controls.enabled,
                        colors = navButtonColors,
                        contentPadding = PaddingValues(vertical = 12.dp),
                        modifier = Modifier.width(88.dp).semantics { contentDescription = "Next slide" }
                    ) {
                        Text(">", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
