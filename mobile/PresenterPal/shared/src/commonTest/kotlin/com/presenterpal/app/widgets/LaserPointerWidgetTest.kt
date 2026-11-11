package com.presenterpal.app.widgets

import com.presenterpal.app.widgets.core.WidgetSize
import com.presenterpal.app.widgets.core.allWidgets
import com.presenterpal.app.widgets.laser.LaserPointerWidget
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

}
