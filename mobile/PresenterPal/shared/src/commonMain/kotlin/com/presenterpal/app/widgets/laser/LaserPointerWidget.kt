package com.presenterpal.app.widgets.laser

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.presenterpal.app.widgets.core.PresenterWidget
import com.presenterpal.app.widgets.core.StubWidgetContent
import com.presenterpal.app.widgets.core.WidgetSize

object LaserPointerWidget : PresenterWidget {
    override val id = "laser-pointer"
    override val displayName = "Laser Pointer"

    // TODO: replace the stub with a dedicated composable per size.
    @Composable
    override fun Content(size: WidgetSize, modifier: Modifier) {
        StubWidgetContent(displayName, size, modifier)
    }
}
