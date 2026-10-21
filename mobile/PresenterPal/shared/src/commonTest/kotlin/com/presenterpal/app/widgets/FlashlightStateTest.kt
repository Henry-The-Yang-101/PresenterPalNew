package com.presenterpal.app.widgets

import com.presenterpal.app.widgets.laser.FlashlightColor
import com.presenterpal.app.widgets.laser.FlashlightState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FlashlightStateTest {

    @Test
    fun startsOffAndRed() {
        val state = FlashlightState()
        assertFalse(state.isOn)
        assertEquals(FlashlightColor.RED, state.color)
    }

    @Test
    fun toggleFlipsPower() {
        val state = FlashlightState()
        state.toggle()
        assertTrue(state.isOn)
        state.toggle()
        assertFalse(state.isOn)
    }

    @Test
    fun changingColorKeepsPower() {
        val state = FlashlightState()
        state.toggle()
        state.color = FlashlightColor.BLUE
        assertTrue(state.isOn)
    }
}
