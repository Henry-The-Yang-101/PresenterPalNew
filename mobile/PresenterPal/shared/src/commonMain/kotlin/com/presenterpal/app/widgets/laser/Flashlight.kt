package com.presenterpal.app.widgets.laser

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.presenterpal.app.ui.Tertiary
import com.presenterpal.app.ui.LocalPresenterFeedback
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import kotlin.math.max
import kotlin.math.min

// The flashlight is designed upright in a W x H box; the horizontal version is the same drawing rotated 90°.
private const val W = 80f
private const val H = 235f

private const val GapCenterY = 46f  // centre of the gap between head and body
private const val GapWidth = 2f   // dp

/** Extra touch width on each side of the flashlight, where there is room, so a thumb needn't hit the narrow drawing. */
private val TouchMargin = 40.dp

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
 *
 * The whole flashlight, head included, is the dot size gauge, filled from the tail up to [level] (0..1): in light
 * grey when off, so the size can still be seen and set, and in [color] over a faded [color] when on.
 *
 * Dragging on the flashlight sets [level] to where the finger is, by calling [onLevelChange]; the tail end is 0
 * and the head end is 1. The touch area is the flashlight's length, a little wider than the drawing where there
 * is room. Leave [onLevelChange] out for a display-only flashlight. Taps are left to the parent
 * ([flashlightToggle]), and [onDraggingChange] says when a drag starts and ends.
 */
@Composable
fun Flashlight(
    isOn: Boolean,
    color: Color,
    level: Float,
    horizontal: Boolean,
    modifier: Modifier = Modifier,
    onLevelChange: ((Float) -> Unit)? = null,
    onDraggingChange: (Boolean) -> Unit = {},
) {
    val bodyBack by animateColorAsState(if (isOn) color.copy(alpha = 0.3f) else Tertiary, tween(250))
    val bodyFill by animateColorAsState(if (isOn) color else Color.White.copy(alpha = 0.35f), tween(250))
    val ratio = if (horizontal) H / W else W / H
    val setLevel by rememberUpdatedState(onLevelChange)
    val setDragging by rememberUpdatedState(onDraggingChange)

    val slider = if (onLevelChange == null) Modifier else Modifier
        .pointerInput(horizontal) {
            // The flashlight points up (or right when sideways); its length is the whole range.
            fun levelAt(position: Offset) =
                (if (horizontal) position.x / size.width else 1f - position.y / size.height).coerceIn(0f, 1f)
            detectDragGestures(
                onDragStart = { setDragging(true); setLevel?.invoke(levelAt(it)) },
                onDragEnd = { setDragging(false) },
                onDragCancel = { setDragging(false) },
                onDrag = { change, _ -> change.consume(); setLevel?.invoke(levelAt(change.position)) },
            )
        }
        .semantics {
            progressBarRangeInfo = ProgressBarRangeInfo(level, 0f..1f)
            setProgress("Dot size") { value -> setLevel?.invoke(value.coerceIn(0f, 1f)); true }
        }
        .widenAcrossLength(horizontal, TouchMargin)

    Canvas(modifier.then(slider).aspectRatio(ratio, matchHeightConstraintsFirst = true)) {
        val scale = size.width / (if (horizontal) H else W)
        fun at(x: Float, y: Float) =
            if (horizontal) Offset((H - y) * scale, x * scale) else Offset(x * scale, y * scale)
        /** The part of the upright drawing between two heights, as a screen rectangle. */
        fun band(fromY: Float, toY: Float): Rect {
            val a = at(0f, fromY)
            val b = at(W, toY)
            return Rect(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y))
        }

        val gap = GapWidth.dp.toPx() / scale
        val outline = { piece: Piece -> roundedPolygon(piece.map { (x, y, _) -> at(x, y) }, piece.map { it.third * scale }) }
        val levelY = H - level.coerceIn(0f, 1f) * H
        val filled = band(levelY, H)
        listOf(head(gap), body(gap)).map(outline).forEach { piece ->
            drawPath(piece, bodyBack)
            clipRect(filled.left, filled.top, filled.right, filled.bottom) { drawPath(piece, bodyFill) }
        }
    }
}

/**
 * Grows the touch area by [margin] on both sides across the flashlight's width, only as far as the constraints
 * allow, so the drawing is never squeezed. Everything after this in the modifier chain is centred in it.
 */
private fun Modifier.widenAcrossLength(horizontal: Boolean, margin: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val extra = margin.roundToPx() * 2
    val width = if (horizontal) placeable.width else (placeable.width + extra).coerceAtMost(constraints.maxWidth)
    val height = if (horizontal) (placeable.height + extra).coerceAtMost(constraints.maxHeight) else placeable.height
    layout(width, height) { placeable.place((width - placeable.width) / 2, (height - placeable.height) / 2) }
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
