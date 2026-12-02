package com.presenterpal.app.widgets.laser

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.presenterpal.app.ui.HapticCue
import com.presenterpal.app.ui.LocalPresenterFeedback
import com.presenterpal.app.ui.PresenterBackHandler
import com.presenterpal.app.ui.PresenterInk
import kotlinx.coroutines.delay

/**
 * One tutorial step. [target] names a control marked with [coachTarget]; without one the bubble sits in the middle.
 * When [done] turns true the step moves on by itself, so "tap the flashlight" ends when the user does it.
 */
data class CoachStep(val text: String, val target: String? = null, val done: Boolean = false)

@Stable
internal class CoachTargets {
    val bounds = mutableStateMapOf<String, Rect>()
}

internal val LocalCoachTargets = staticCompositionLocalOf<CoachTargets?> { null }

/** Lets a running walkthrough point at this element. Does nothing outside a [CoachMarkHost]. */
fun Modifier.coachTarget(id: String): Modifier = composed {
    val targets = LocalCoachTargets.current ?: return@composed this
    DisposableEffect(targets, id) { onDispose { targets.bounds.remove(id) } }
    onGloballyPositioned { targets.bounds[id] = it.boundsInRoot() }
}

/** Below this height there is no room to point at anything, so the tip becomes a strip along the bottom. */
private val CompactHeight = 180.dp
private val SpotlightPadding = 6.dp
private const val AutoAdvanceMillis = 600L

/**
 * Shows [content] and, while [active], walks through [steps] over it. The dimmed area lets touches through,
 * so the user can try each control while its tip is showing. [onFinish] runs on the last step or on Skip.
 */
@Composable
fun CoachMarkHost(
    active: Boolean,
    steps: List<CoachStep>,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val targets = remember { CoachTargets() }
    Box(modifier) {
        CompositionLocalProvider(LocalCoachTargets provides targets) { content() }
        if (active && steps.isNotEmpty()) CoachOverlay(steps, targets, onFinish)
    }
}

@Composable
private fun CoachOverlay(steps: List<CoachStep>, targets: CoachTargets, onFinish: () -> Unit) {
    val feedback = LocalPresenterFeedback.current
    val finish by rememberUpdatedState(onFinish)
    var index by remember { mutableIntStateOf(0) }
    val step = steps[index.coerceIn(steps.indices)]
    val last = index >= steps.lastIndex
    val advance: () -> Unit = {
        feedback.haptic(HapticCue.Selection)
        if (last) finish() else index++
    }
    PresenterBackHandler(true) { feedback.haptic(); finish() }

    // Only a change to done counts, so a step that starts out satisfied still waits for the user.
    val doneAtStart = remember(index) { step.done }
    LaunchedEffect(index, step.done) {
        if (step.done && !doneAtStart) {
            delay(AutoAdvanceMillis)
            advance()
        }
    }

    var origin by remember { mutableStateOf(Offset.Zero) }
    var heightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val compact = heightPx > 0 && with(density) { heightPx.toDp() } < CompactHeight
    val spot = step.target?.let(targets.bounds::get)?.translate(-origin)
        ?.inflate(with(density) { SpotlightPadding.toPx() })
    val ring = MaterialTheme.colorScheme.primary

    Box(Modifier.fillMaxSize().onGloballyPositioned {
        origin = it.boundsInRoot().topLeft
        heightPx = it.size.height
    }) {
        if (!compact) {
            Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
                drawRect(Color.Black.copy(alpha = 0.55f))
                if (spot != null) {
                    val radius = CornerRadius(minOf(spot.width, spot.height, 48.dp.toPx()) / 2)
                    drawRoundRect(Color.Black, spot.topLeft, spot.size, radius, blendMode = BlendMode.Clear)
                    drawRoundRect(ring, spot.topLeft, spot.size, radius, style = Stroke(2.dp.toPx()))
                }
            }
        }
        val margin = with(density) { 12.dp.roundToPx() }
        val gap = with(density) { 10.dp.roundToPx() }
        Box(Modifier.fillMaxSize().layout { measurable, constraints ->
            val maxWidth = (constraints.maxWidth - margin * 2).coerceAtLeast(0)
            val bubble = measurable.measure(Constraints(maxWidth = maxWidth, maxHeight = constraints.maxHeight))
            layout(constraints.maxWidth, constraints.maxHeight) {
                val maxX = (constraints.maxWidth - bubble.width - margin).coerceAtLeast(margin)
                val maxY = (constraints.maxHeight - bubble.height - margin).coerceAtLeast(0)
                val (x, y) = when {
                    compact -> (constraints.maxWidth - bubble.width) / 2 to maxY
                    spot == null -> (constraints.maxWidth - bubble.width) / 2 to (constraints.maxHeight - bubble.height) / 2
                    else -> {
                        val centredX = (spot.center.x - bubble.width / 2f).toInt().coerceIn(margin, maxX)
                        val roomBelow = constraints.maxHeight - spot.bottom
                        val below = roomBelow >= spot.top
                        centredX to (if (below) spot.bottom.toInt() + gap else spot.top.toInt() - gap - bubble.height)
                    }
                }
                bubble.place(x, y.coerceIn(minOf(margin, maxY), maxY))
            }
        }) {
            CoachBubble(step.text, index, steps.size, compact, onSkip = { feedback.haptic(); finish() }, onNext = advance)
        }
    }
}

@Composable
private fun CoachBubble(
    text: String,
    index: Int,
    count: Int,
    compact: Boolean,
    onSkip: () -> Unit,
    onNext: () -> Unit,
) {
    // Surface swallows touches, so taps on the tip never reach the control underneath.
    Surface(
        Modifier.widthIn(max = if (compact) 560.dp else 320.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = PresenterInk,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        // Each frame of the fade carries its own step, so the outgoing tip keeps its text and buttons.
        AnimatedContent(index to text, transitionSpec = { fadeIn(tween(120)) togetherWith fadeOut(tween(80)) },
            label = "Tip") { (index, text) ->
            val last = index >= count - 1
            val message = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            if (compact) {
                Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(text, message.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall)
                    if (!last) TextButton(onSkip) { Text("Skip") }
                    TextButton(onNext) { Text(if (last) "Got it" else "Next", fontWeight = FontWeight.SemiBold) }
                }
            } else {
                Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp)) {
                    Text(text, message.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.End) {
                        Text("${index + 1} of $count", style = MaterialTheme.typography.labelMedium,
                            color = PresenterInk.copy(alpha = 0.6f))
                        Spacer(Modifier.weight(1f))
                        if (!last) TextButton(onSkip) { Text("Skip") }
                        TextButton(onNext) { Text(if (last) "Got it" else "Next", fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
        }
    }
}
