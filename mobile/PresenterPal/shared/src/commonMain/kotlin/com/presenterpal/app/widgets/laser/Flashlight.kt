package com.presenterpal.app.widgets.laser

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.presenterpal.app.ui.Tertiary
import com.presenterpal.app.ui.LocalPresenterFeedback
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.min

// The flashlight is designed upright in a W x H box; the horizontal version is the same drawing rotated 90°.
private const val W = 80f
private const val H = 235f

private const val GapCenterY = 46f  // centre of the gap between head and body
private const val GapWidth = 2f   // dp

/** An upright piece's outline, clockwise from the top-left, as (x, y, corner radius). */
private typealias Piece = List<Triple<Float, Float, Float>>

private fun head(gap: Float): Piece = listOf(
    Triple(0f, 0f, 9f),
    Triple(80f, 0f, 9f),
    Triple(80f, GapCenterY - gap / 2, 3f),
    Triple(0f, GapCenterY - gap / 2, 3f),
)

private fun body(gap: Float): Piece = listOf(
    Triple(0f, GapCenterY + gap / 2, 3f),
    Triple(80f, GapCenterY + gap / 2, 3f),
    Triple(80f, 50f, 3f),
    Triple(61f, 85f, 3f),
    Triple(61f, 235f, 10f),
    Triple(19f, 235f, 10f),
    Triple(19f, 85f, 3f),
    Triple(0f, 50f, 3f),
)

/**
 * Flashlight drawing. Size it with a height (or width, if [horizontal]) and it keeps its aspect ratio.
 * Handles no input itself; put [flashlightToggle] on a larger parent so the touch target is generous.
 */
@Composable
fun Flashlight(isOn: Boolean, color: Color, horizontal: Boolean, modifier: Modifier = Modifier) {
    val fill by animateColorAsState(if (isOn) color else Tertiary, tween(250))
    val ratio = if (horizontal) H / W else W / H

    Canvas(modifier.aspectRatio(ratio, matchHeightConstraintsFirst = true)) {
        val scale = size.width / (if (horizontal) H else W)
        fun at(x: Float, y: Float) =
            if (horizontal) Offset((H - y) * scale, x * scale) else Offset(x * scale, y * scale)

        val gap = GapWidth.dp.toPx() / scale
        listOf(head(gap), body(gap)).forEach { piece ->
            drawPath(roundedPolygon(piece.map { (x, y, _) -> at(x, y) }, piece.map { it.third * scale }), fill)
        }
    }
}

/** Makes the whole area a switch that toggles [state], with no ripple. */
@Composable
fun Modifier.flashlightToggle(state: FlashlightState, enabled: Boolean, onToggle: () -> Unit): Modifier {
    val feedback = LocalPresenterFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    return this.graphicsLayer { scaleX = if (pressed) .97f else 1f; scaleY = scaleX; alpha = if (enabled) 1f else .45f }
        .semantics { contentDescription = "Laser pointer" }
        .toggleable(value = state.isOn && enabled, enabled = enabled, interactionSource = interaction,
            indication = null, role = Role.Switch, onValueChange = { feedback.haptic(); onToggle() })
}

/** Polygon through [points] with each corner rounded by the matching radius. */
internal fun roundedPolygon(points: List<Offset>, radii: List<Float>): Path {
    val path = Path()
    val n = points.size
    for (i in 0 until n) {
        val cur = points[i]
        val toPrev = points[(i + n - 1) % n] - cur
        val toNext = points[(i + 1) % n] - cur
        val start = cur + toPrev / toPrev.getDistance() * min(radii[i], toPrev.getDistance() / 2)
        val end = cur + toNext / toNext.getDistance() * min(radii[i], toNext.getDistance() / 2)
        if (i == 0) path.moveTo(start.x, start.y) else path.lineTo(start.x, start.y)
        path.quadraticTo(cur.x, cur.y, end.x, end.y)
    }
    path.close()
    return path
}
