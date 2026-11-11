package com.presenterpal.app.widgets.laser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.presenterpal.app.ui.AccentRed
import com.presenterpal.app.ui.GlassInk
import com.presenterpal.app.widgets.core.LocalPenControls
import com.presenterpal.app.widgets.core.LocalPointerControls
import com.presenterpal.app.widgets.laser.orientation.Orientation
import com.presenterpal.app.widgets.laser.orientation.rememberOrientation
import com.presenterpal.app.widgets.laser.orientation.wrapDegrees
import kotlinx.coroutines.delay
import kotlin.uuid.Uuid

// The phone aims across 50° horizontally and 30° vertically, centered at calibration.
internal fun penPosition(center: Orientation?, current: Orientation?): Pair<Double, Double> {
    if (center == null || current == null) return 0.5 to 0.5
    val x = 0.5 + wrapDegrees(current.yaw - center.yaw) / 50
    val y = 0.5 - (current.pitch - center.pitch) / 30
    return x.coerceIn(0.0, 1.0) to y.coerceIn(0.0, 1.0)
}

@Composable
internal fun PenWidget(onLaser: () -> Unit, modifier: Modifier = Modifier) {
    val pen = LocalPenControls.current
    val target = pen.target
    val controls by rememberUpdatedState(pen)
    val orientation = rememberOrientation(target != null)
    var center by remember(target?.instanceId) { mutableStateOf<Orientation?>(null) }
    var strokeId by remember(target) { mutableStateOf<String?>(null) }
    fun reading() = orientation.value?.takeIf { it.yaw.isFinite() && it.pitch.isFinite() }

    if (target != null) {
        DisposableEffect(target) { onDispose { controls.stop(target) } }
        LaunchedEffect(target) {
            // One sender, so a slow socket cannot build up coroutines of stale points.
            while (true) {
                val current = reading()
                if (center == null) center = current
                val (x, y) = penPosition(center, current)
                controls.move(target, x, y, strokeId)
                delay(40)
            }
        }
    }

    val toolColors = ButtonDefaults.textButtonColors(
        contentColor = GlassInk, disabledContentColor = GlassInk.copy(alpha = 0.38f),
    )
    Column(modifier.fillMaxSize().padding(horizontal = 8.dp).padding(bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onLaser, colors = toolColors) { Text("Laser") }
            TextButton(enabled = target != null, colors = toolColors, onClick = {
                strokeId = null
                target?.let(pen.erase)
            }) { Text("Erase all") }
            TextButton(enabled = target != null, colors = toolColors, onClick = {
                strokeId = null
                center = reading()
            }) { Text("Recalibrate") }
        }
        val writing = strokeId != null
        val label = when {
            target == null && !LocalPointerControls.current.enabled -> "Start the slideshow to use the pen"
            target == null -> "Pen unavailable"
            writing -> "Stop writing"
            else -> "Start writing"
        }
        Button(
            onClick = { strokeId = if (writing) null else Uuid.random().toString() },
            enabled = target != null,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (writing) AccentRed else GlassInk,
                contentColor = Color.Black,
            ),
        ) { Text(label) }
    }
}
