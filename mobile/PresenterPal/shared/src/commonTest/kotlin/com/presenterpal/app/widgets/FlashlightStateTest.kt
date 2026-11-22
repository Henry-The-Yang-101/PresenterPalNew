package com.presenterpal.app.widgets

import com.presenterpal.app.ui.toHex
import com.presenterpal.app.widgets.laser.FlashlightColor
import com.presenterpal.app.widgets.laser.FlashlightState
import com.presenterpal.app.widgets.laser.MaxDotSize
import com.presenterpal.app.widgets.laser.MinDotSize
import com.presenterpal.app.widgets.laser.sizePercent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FlashlightStateTest {
    @Test
    fun powerTogglesWithoutChangingColorOrSize() {
        val state = FlashlightState()
        assertFalse(state.isOn)
        assertEquals(FlashlightColor.RED, state.color)
        state.color = FlashlightColor.BLUE
        state.updateLevel(0.8f)
        state.toggle()
        assertTrue(state.isOn)
        assertEquals(FlashlightColor.BLUE, state.color)
        state.color = FlashlightColor.GREEN
        assertTrue(state.isOn)
        state.toggle()
        assertFalse(state.isOn)
        assertEquals(FlashlightColor.GREEN, state.color)
        assertEquals(0.8f, state.level)
    }

    @Test
    fun dotSizeMapsAndClampsTheLevelOntoTheSizeRange() {
        val state = FlashlightState()
        assertEquals(22, state.dotSize)
        for ((level, clamped, size) in listOf(
            Triple(0f, 0f, MinDotSize), Triple(1f, 1f, MaxDotSize),
            Triple(1.7f, 1f, MaxDotSize), Triple(-0.3f, 0f, MinDotSize),
        )) {
            state.updateLevel(level)
            assertEquals(clamped, state.level)
            assertEquals(size, state.dotSize)
        }
    }

    @Test
    fun sizePercentRoundsAndClamps() {
        assertEquals(0, sizePercent(0f))
        assertEquals(38, sizePercent(0.375f))
        assertEquals(100, sizePercent(2f))
    }

    @Test
    fun colorsSerialiseAsUppercaseHex() {
        assertEquals("#EA4D47", FlashlightColor.RED.color.toHex())
        assertEquals("#E8FF6A", FlashlightColor.YELLOW.color.toHex())
        assertEquals("#92FF5A", FlashlightColor.GREEN.color.toHex())
        assertEquals("#4A4AFF", FlashlightColor.BLUE.color.toHex())
    }
}
