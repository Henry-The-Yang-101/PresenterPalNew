package com.presenterpal.app.widgets

import com.presenterpal.app.widgets.core.WidgetSize
import com.presenterpal.app.widgets.core.allWidgets
import com.presenterpal.app.widgets.currentslide.CurrentSlideWidget
import com.presenterpal.app.widgets.laser.LaserPointerWidget
import com.presenterpal.app.widgets.nextslide.NextSlideWidget
import com.presenterpal.app.widgets.pacingtimer.PacingTimerWidget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WidgetRegistryTest {

    @Test
    fun registeredWidgetsKeepUniquePersistedIds() {
        val ids = allWidgets.map { it.id }
        assertEquals(ids.size, ids.toSet().size, "Duplicate widget ids: $ids")
        mapOf(
            "laser-pointer" to LaserPointerWidget,
            "current-slide" to CurrentSlideWidget,
            "next-slide" to NextSlideWidget,
            "pacing-timer" to PacingTimerWidget,
        ).forEach { (id, widget) ->
            assertTrue(widget in allWidgets, "$id is missing from the registry")
            assertEquals(id, widget.id)
        }
    }

    @Test
    fun everyWidgetSupportsAtLeastOneSize() {
        allWidgets.forEach { assertTrue(it.supportedSizes.isNotEmpty(), "${it.id} supports no sizes") }
    }

    @Test
    fun sizesCycleRoundRobin() {
        assertEquals(WidgetSize.HALF, WidgetSize.FULL.next())
        assertEquals(WidgetSize.QUARTER, WidgetSize.HALF.next())
        assertEquals(WidgetSize.FULL, WidgetSize.QUARTER.next())
    }
}
