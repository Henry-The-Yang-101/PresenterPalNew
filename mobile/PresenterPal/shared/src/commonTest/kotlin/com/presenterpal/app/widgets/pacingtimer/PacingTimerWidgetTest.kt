
package com.presenterpal.app.widgets.pacingtimer

import kotlin.test.Test
import kotlin.test.assertEquals

class PacingTimerWidgetTest {

    @Test
    fun widgetIdIsCorrect() {
        assertEquals("pacing-timer", PacingTimerWidget.id)
    }

    @Test
    fun widgetDisplayNameIsCorrect() {
        assertEquals("Stopwatch", PacingTimerWidget.displayName)
    }

    @Test
    fun elapsedTimeRemainsReadableAcrossMinutesAndHours() {
        assertEquals("00:00", formatElapsedTime(0))
        assertEquals("00:59", formatElapsedTime(59))
        assertEquals("01:00", formatElapsedTime(60))
        assertEquals("59:59", formatElapsedTime(3599))
        assertEquals("1:00:00", formatElapsedTime(3600))
        assertEquals("12:34:56", formatElapsedTime(45_296))
    }
}
