package com.presenterpal.app.widgets.laser

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.WidgetSize
import com.presenterpal.app.widgets.laser.sizes.LaserFull
import com.presenterpal.app.widgets.laser.sizes.LaserHalf
import com.presenterpal.app.widgets.laser.sizes.LaserQuarter

object LaserPointerWidget : PresenterWidget {
    override val id = "laser-pointer"
    override val displayName = "Laser Pointer"

    // TODO: move into the shared session once the desktop connection exists.
    private val state = FlashlightState()

    @Composable
    override fun Content(size: WidgetSize, modifier: Modifier) {
        when (size) {
            WidgetSize.FULL -> LaserFull(state, modifier)
            WidgetSize.HALF -> LaserHalf(state, modifier)
            WidgetSize.QUARTER -> LaserQuarter(state, modifier)
        }
    }
}
