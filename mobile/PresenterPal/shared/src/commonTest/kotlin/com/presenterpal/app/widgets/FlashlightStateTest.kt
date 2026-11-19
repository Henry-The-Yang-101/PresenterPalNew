package com.presenterpal.app.widgets

import com.presenterpal.app.ui.AccentBlue
import com.presenterpal.app.ui.AccentGreen
import com.presenterpal.app.ui.AccentRed
import com.presenterpal.app.ui.AccentYellow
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

    @Test
    fun toggleKeepsColor() {
        val state = FlashlightState()
        state.color = FlashlightColor.GREEN
        state.toggle()
        state.toggle()
        assertEquals(FlashlightColor.GREEN, state.color)
    }

    @Test
    fun colorsUseTheSharedAccents() {
        assertEquals(AccentRed, FlashlightColor.RED.color)
        assertEquals(AccentYellow, FlashlightColor.YELLOW.color)
        assertEquals(AccentGreen, FlashlightColor.GREEN.color)
        assertEquals(AccentBlue, FlashlightColor.BLUE.color)
    }

    @Test
    fun colorsAreDistinctAndLabelled() {
        val colors = FlashlightColor.entries
        assertEquals(colors.size, colors.map { it.color }.toSet().size)
        assertEquals(colors.size, colors.map { it.label }.toSet().size)
        assertTrue(colors.all { it.label.isNotBlank() })
    }

    @Test
    fun eachStateIsIndependent() {
        val a = FlashlightState()
        val b = FlashlightState()
        a.toggle()
        a.color = FlashlightColor.BLUE
        assertFalse(b.isOn)
        assertEquals(FlashlightColor.RED, b.color)
    }

    @Test
    fun dotSizeMapsTheLevelOntoTheSizeRange() {
        val state = FlashlightState()
        assertEquals(22, state.dotSize) // Matches the fixed size before the control existed.
        state.updateLevel(0f)
        assertEquals(MinDotSize, state.dotSize)
        state.updateLevel(1f)
        assertEquals(MaxDotSize, state.dotSize)
    }

    @Test
    fun levelIsClamped() {
        val state = FlashlightState()
        state.updateLevel(1.7f)
        assertEquals(1f, state.level)
        state.updateLevel(-0.3f)
        assertEquals(0f, state.level)
    }

    @Test
    fun toggleKeepsTheSize() {
        val state = FlashlightState()
        state.updateLevel(0.8f)
        state.toggle()
        state.toggle()
        assertEquals(0.8f, state.level)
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
