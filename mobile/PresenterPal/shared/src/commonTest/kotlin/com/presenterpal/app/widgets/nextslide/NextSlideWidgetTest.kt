
package com.presenterpal.app.widgets.nextslide

import com.presenterpal.app.widgets.core.WidgetSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NextSlideWidgetTest {

    @Test
    fun fullSizeIsAvailable() {
        assertTrue(WidgetSize.FULL in WidgetSize.entries)
    }

    @Test
    fun halfSizeIsAvailable() {
        assertTrue(WidgetSize.HALF in WidgetSize.entries)
    }

    @Test
    fun quarterSizeIsAvailable() {
        assertEquals(3, WidgetSize.entries.size)
        assertTrue(WidgetSize.QUARTER in WidgetSize.entries)
    }
}
