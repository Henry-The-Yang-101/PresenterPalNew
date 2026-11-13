package com.presenterpal.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.presenterpal.app.pairing.PairingPhase
import com.presenterpal.app.pairing.PairingState
import kotlin.test.*

class PresenterThemeTest {
    @Test
    fun `dark mode requires an open approved connected active presentation`() {
        for (phase in PairingPhase.entries) {
            for (open in listOf(false, true)) for (connected in listOf(false, true)) for (started in listOf(false, true)) {
                val state = PairingState(phase = phase, presentationOpen = open,
                    desktopConnected = connected, presentationStarted = started)
                assertEquals(phase == PairingPhase.PRESENTING && open && connected && started,
                    state.usesDarkTheme, "$phase open=$open connected=$connected started=$started")
            }
        }
    }

    @Test
    fun `both palettes share beige fills and readable text pairs`() {
        fun contrast(a: Color, b: Color): Double {
            val light = maxOf(a.luminance(), b.luminance()).toDouble()
            val dark = minOf(a.luminance(), b.luminance()).toDouble()
            return (light + 0.05) / (dark + 0.05)
        }
        for (colors in listOf(PresenterLightColors, PresenterDarkColors)) {
            assertEquals(Color(0xFFEEB267), colors.primary)
            for ((foreground, background) in listOf(
                colors.onPrimary to colors.primary,
                colors.onBackground to colors.background,
                colors.onSurface to colors.surface,
                colors.onSurfaceVariant to colors.surface,
                colors.onSurfaceVariant to colors.surfaceVariant,
                colors.secondary to colors.surface,
                colors.error to colors.surface,
            )) assertTrue(contrast(foreground, background) >= 4.5, "Unreadable text pair: $foreground / $background")
        }
    }
}
