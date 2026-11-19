package com.presenterpal.app.widgets.laser

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.presenterpal.app.ui.Tertiary

private const val PenWidth = 46f
private const val PenHeight = 166f

@Composable
internal fun Pen(writing: Boolean, enabled: Boolean, color: Color, modifier: Modifier = Modifier) {
    // A held drawing tool follows the finger immediately, including quick strokes.
    val fill = if (writing) color else Tertiary.copy(alpha = if (enabled) 1f else 0.45f)
    Canvas(modifier.aspectRatio(PenWidth / PenHeight, matchHeightConstraintsFirst = true)) {
        if (size.width <= 0f) return@Canvas
        val scale = size.width / PenWidth
        val gap = (1.dp.toPx() / scale).coerceAtMost(8f)
        fun piece(points: List<Offset>, radii: List<Float>) =
            drawPath(roundedPolygon(points.map { it * scale }, radii.map { it * scale }), fill)

        piece(
            listOf(Offset(23f, 0f), Offset(46f, 35f - gap), Offset(0f, 35f - gap)),
            listOf(2f, 3f, 3f),
        )
        piece(
            listOf(Offset(0f, 35f + gap), Offset(46f, 35f + gap), Offset(46f, 166f), Offset(0f, 166f)),
            listOf(3f, 3f, 10f, 10f),
        )
    }
}
