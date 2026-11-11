package com.presenterpal.app.widgets

import com.presenterpal.app.widgets.core.WidgetSize
import com.presenterpal.app.widgets.core.allWidgets
import com.presenterpal.app.widgets.laser.LaserPointerWidget
import com.presenterpal.app.widgets.laser.orientation.Orientation
import com.presenterpal.app.widgets.laser.penPosition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LaserPointerWidgetTest {

    @Test
    fun isRegistered() {
        assertTrue(allWidgets.any { it === LaserPointerWidget })
    }

    @Test
    fun hasAStableIdAndName() {
        assertEquals("laser-pointer", LaserPointerWidget.id)
        assertEquals("Laser Pointer", LaserPointerWidget.displayName)
    }

    @Test
    fun supportsEverySize() {
        assertEquals(WidgetSize.entries.toSet(), LaserPointerWidget.supportedSizes.toSet())
    }

    @Test
    fun penAimCentersAtCalibrationAndWrapsAndClampsMotion() {
        val center = Orientation(179.0, 8.0)
        assertEquals(0.5 to 0.5, penPosition(center, center))
        assertEquals(0.5 to 0.5, penPosition(null, center))
        assertEquals(0.54 to 0.4, penPosition(center, Orientation(-179.0, 11.0)))
        assertEquals(1.0 to 0.0, penPosition(center, Orientation(-130.0, 30.0)))
        assertEquals(0.0 to 1.0, penPosition(center, Orientation(140.0, -20.0)))
    }
}
