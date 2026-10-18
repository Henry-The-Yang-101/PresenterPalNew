package com.presenterpal.app

import com.presenterpal.app.events.*
import com.presenterpal.app.widgets.core.SlideControls
import kotlin.test.*

class VolumeButtonSourceTest {
    @Test fun hardwareAndSoftwareUseSameCallbacksAndStopDoesNotReplay() {
        var next = 0
        var previous = 0
        val controls = SlideControls(true, { next++ }, { previous++ })
        val source = HardwareVolumeButtonSource()
        assertFalse(source.press(VolumeEvent.UP))
        source.start({ controls.handleVolume(VolumeEvent.UP) }, { controls.handleVolume(VolumeEvent.DOWN) })
        assertTrue(source.press(VolumeEvent.UP))
        assertTrue(source.press(VolumeEvent.DOWN))
        controls.next()
        assertEquals(2, next)
        assertEquals(1, previous)
        source.stop()
        assertFalse(source.press(VolumeEvent.UP))
        controls.copy(enabled = false).handleVolume(VolumeEvent.DOWN)
        assertEquals(1, previous)
    }
}
