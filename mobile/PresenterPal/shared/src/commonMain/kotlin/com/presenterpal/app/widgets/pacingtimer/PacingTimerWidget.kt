package com.presenterpal.app.widgets.pacingtimer

import com.presenterpal.app.ui.PresenterTextButton
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RotateCcw
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.WidgetSize
import kotlinx.coroutines.delay
import kotlin.math.min

private val SecondaryText: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

object PacingTimerWidget : PresenterWidget {
    // Keep saved layout assignments compatible with the former countdown widget.
    override val id = "pacing-timer"
    override val displayName = "Stopwatch"

    @Composable
    override fun Content(size: WidgetSize, modifier: Modifier) {
        val controls = LocalStopwatchControls.current
        val stopwatch = controls.stopwatch
        var seconds by remember(stopwatch) { mutableLongStateOf(stopwatch.elapsed().inWholeSeconds) }
        LaunchedEffect(stopwatch) {
            do {
                seconds = stopwatch.elapsed().inWholeSeconds
                if (stopwatch.isRunning) delay(100)
            } while (stopwatch.isRunning)
        }
        val status = when {
            stopwatch.isRunning -> "Presenting"
            stopwatch.hasStarted -> "Paused"
            else -> "Start slideshow to begin"
        }
        val tint = if (stopwatch.isRunning) MaterialTheme.colorScheme.secondary else SecondaryText

        Column(modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Stopwatch", Modifier.weight(1f), color = SecondaryText, fontSize = 14.sp)
                PresenterTextButton(onClick = controls.reset, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Lucide.RotateCcw, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.width(6.dp))
                    Text("Reset", color = MaterialTheme.colorScheme.onSurface)
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (size == WidgetSize.QUARTER || maxHeight < 150.dp) {
                    val ringDiameter = min(64f, maxHeight.value).coerceAtLeast(0f).dp
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        StopwatchRing(seconds, tint, Modifier.size(ringDiameter))
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            ElapsedTime(seconds, if (seconds >= 3600) 28f else 34f)
                            Text(status, color = tint, fontSize = 12.sp, textAlign = TextAlign.Center)
                        }
                    }
                } else {
                    val diameter = min(maxWidth.value - 24, maxHeight.value - 16).coerceAtLeast(0f)
                    Box(Modifier.size(diameter.dp), contentAlignment = Alignment.Center) {
                        StopwatchRing(seconds, tint, Modifier.fillMaxSize())
                        Column(horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val characters = formatElapsedTime(seconds).length
                            ElapsedTime(seconds, min(if (size == WidgetSize.FULL) 48f else 36f,
                                diameter * 0.72f / (characters * 0.61f)))
                            Text(status, Modifier.widthIn(max = (diameter * 0.7f).dp), color = tint,
                                fontSize = 13.sp, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ElapsedTime(seconds: Long, fontSize: Float) {
    Text(formatElapsedTime(seconds), color = MaterialTheme.colorScheme.onSurface, fontSize = fontSize.sp,
        fontWeight = FontWeight.Bold, fontFamily = FontFamily.SansSerif, style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"), maxLines = 1)
}

@Composable
private fun StopwatchRing(seconds: Long, tint: Color, modifier: Modifier) {
    val trackColor = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.padding(6.dp)) {
        val strokeWidth = size.minDimension * 0.065f
        val inset = strokeWidth / 2
        val arcSize = Size((size.width - strokeWidth).coerceAtLeast(0f), (size.height - strokeWidth).coerceAtLeast(0f))
        drawArc(trackColor, -90f, 360f, false, Offset(inset, inset), arcSize,
            style = Stroke(strokeWidth, cap = StrokeCap.Round))
        // The sweep marks seconds within the current minute, with no countdown target.
        val sweep = (seconds % 60) * 6f
        if (sweep > 0f) drawArc(tint, -90f, sweep, false, Offset(inset, inset), arcSize,
            style = Stroke(strokeWidth, cap = StrokeCap.Round))
    }
}
