package com.presenterpal.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val GlassInk = Color(0xFF1C1C1E)

private val GlassShape = RoundedCornerShape(28.dp)
private val GlassFill = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.60f), Color.White.copy(alpha = 0.32f)),
)
private val GlassEdge = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.95f), Color.White.copy(alpha = 0.25f)),
)

/** Frosted, light, iOS-style panel. Reads best on top of [GlassBackdrop]. */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .clip(GlassShape)
            .background(GlassFill)
            .border(1.dp, GlassEdge, GlassShape),
        contentAlignment = contentAlignment,
        content = content,
    )
}

/** Large glass button with a generous touch target, for use while presenting. */
@Composable
fun GlassButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    GlassPanel(
        modifier = modifier
            .heightIn(min = 72.dp)
            .clip(GlassShape)
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Text(label, color = GlassInk, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Soft pastel backdrop with coloured blobs, so the glass panels in front of it have something to frost. */
fun Modifier.glassBackdrop(): Modifier = this
    .background(Brush.linearGradient(listOf(Color(0xFFEDE7FF), Color(0xFFDDF0FF))))
    .drawBehind {
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFFB9A6FF).copy(alpha = 0.55f), Color.Transparent),
                center = Offset(size.width * 0.15f, size.height * 0.2f),
                radius = size.width * 0.8f,
            ),
            radius = size.width * 0.8f,
            center = Offset(size.width * 0.15f, size.height * 0.2f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFF8FD3FF).copy(alpha = 0.55f), Color.Transparent),
                center = Offset(size.width * 0.9f, size.height * 0.75f),
                radius = size.width * 0.9f,
            ),
            radius = size.width * 0.9f,
            center = Offset(size.width * 0.9f, size.height * 0.75f),
        )
    }
