package com.presenterpal.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview

import android.graphics.Color
import androidx.activity.SystemBarStyle
import com.presenterpal.app.ui.PresenterTheme
import com.presenterpal.app.harness.WidgetHarness

import android.view.KeyEvent
import com.presenterpal.app.events.VolumeEvent
import com.presenterpal.app.events.HardwareVolumeButtonSource

class MainActivity : ComponentActivity() {
    private val volumeButtons = HardwareVolumeButtonSource()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        val credentialStore = AndroidCredentialStore(applicationContext)

        setContent {
            App(credentialStore, volumeButtons, onAppearanceChanged = { dark ->
                val bars = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                    else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            })
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val volumeEvent = when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> VolumeEvent.UP
            KeyEvent.KEYCODE_VOLUME_DOWN -> VolumeEvent.DOWN
            else -> null
        }
        if (volumeEvent != null && volumeButtons.press(volumeEvent)) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onPause() {
        volumeButtons.stop()
        super.onPause()
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    PresenterTheme(dark = false) { WidgetHarness() }
}
