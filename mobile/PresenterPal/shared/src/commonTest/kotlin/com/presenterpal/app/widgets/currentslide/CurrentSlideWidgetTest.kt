package com.presenterpal.app.widgets.currentslide

import com.presenterpal.app.widgets.core.WidgetSize
import com.presenterpal.app.widgets.core.allWidgets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CurrentSlideWidgetTest {

    @Test
    fun isRegistered() {
        assertTrue(allWidgets.any { it === CurrentSlideWidget })
    }

    @Test
    fun hasAStableIdAndName() {
        assertEquals("current-slide", CurrentSlideWidget.id)
        assertEquals("Current Slide", CurrentSlideWidget.displayName)
    }

    @Test
    fun supportsEverySize() {
        assertEquals(WidgetSize.entries.toSet(), CurrentSlideWidget.supportedSizes.toSet())
    }
}
