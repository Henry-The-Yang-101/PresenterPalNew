
package com.presenterpal.app.widgets.pacingtimer

import com.presenterpal.app.widgets.core.WidgetSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PacingTimerWidgetTest {

    @Test
    fun widgetIdIsCorrect() {
        assertEquals("pacing-timer", PacingTimerWidget.id)
    }

    @Test
    fun widgetDisplayNameIsCorrect() {
        assertEquals("Pacing Timer", PacingTimerWidget.displayName)
    }

    @Test
    fun allThreeWidgetSizesExist() {
        val sizes = WidgetSize.entries

        assertTrue(WidgetSize.FULL in sizes)
        assertTrue(WidgetSize.HALF in sizes)
        assertTrue(WidgetSize.QUARTER in sizes)
    }
}
