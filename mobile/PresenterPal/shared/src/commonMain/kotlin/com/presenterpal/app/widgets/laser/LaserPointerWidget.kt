package com.presenterpal.app.widgets.laser

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.presenterpal.app.ui.GlassInk
import com.presenterpal.app.widgets.core.LocalPointerControls
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.WidgetSize
import com.presenterpal.app.widgets.laser.orientation.OrientationReadout
import com.presenterpal.app.widgets.laser.sizes.LaserFull
import com.presenterpal.app.widgets.laser.sizes.LaserHalf
import com.presenterpal.app.widgets.laser.sizes.LaserQuarter
import kotlinx.coroutines.delay

/** The desktop hides the dot after half a second of silence, so repeat well inside that. */
const val PointerRepeatMillis = 200L

object LaserPointerWidget : PresenterWidget {
    override val id = "laser-pointer"
    override val displayName = "Laser Pointer"

    // TODO: move into the shared session once the desktop connection exists.
    private val state = FlashlightState()
    private var penOwner by mutableStateOf<Any?>(null)

    @Composable
    override fun Content(size: WidgetSize, modifier: Modifier) {
        val instance = remember { Any() }
        DisposableEffect(instance) {
            onDispose { if (penOwner === instance) penOwner = null }
        }
        if (penOwner === instance) {
            PenWidget(onLaser = { penOwner = null }, modifier = modifier)
            return
        }
        if (penOwner == null) PointerBroadcast(state)
        Box(modifier) {
            val fill = Modifier.fillMaxSize()
            when (size) {
                WidgetSize.FULL -> LaserFull(state, fill)
                WidgetSize.HALF -> LaserHalf(state, fill)
                WidgetSize.QUARTER -> LaserQuarter(state, fill)
            }
            OrientationReadout(state.isOn, Modifier.align(Alignment.TopCenter).padding(top = 8.dp))
            TextButton(onClick = { penOwner = instance }, modifier = Modifier.align(Alignment.TopStart)) {
                Text("Pen", color = GlassInk)
            }
        }
    }
}

/** Keeps the dot on the desktop while the flashlight is on. Leaving the screen or switching it off stops the updates. */
@Composable
private fun PointerBroadcast(state: FlashlightState) {
    val pointer = LocalPointerControls.current
    val send by rememberUpdatedState(pointer.send)
    if (state.isOn && pointer.enabled) {
        LaunchedEffect(state.color) {
            while (true) {
                send(0.5f, 0.5f, state.color.color)
                delay(PointerRepeatMillis)
            }
        }
    }
}
