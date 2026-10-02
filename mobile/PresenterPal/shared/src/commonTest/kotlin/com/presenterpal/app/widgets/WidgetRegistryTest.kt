package com.presenterpal.app.widgets

import com.presenterpal.app.widgets.core.WidgetSize
import com.presenterpal.app.widgets.core.allWidgets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WidgetRegistryTest {

    @Test
    fun widgetIdsAreUnique() {
        val ids = allWidgets.map { it.id }
        assertEquals(ids.size, ids.toSet().size, "Duplicate widget ids: $ids")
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
