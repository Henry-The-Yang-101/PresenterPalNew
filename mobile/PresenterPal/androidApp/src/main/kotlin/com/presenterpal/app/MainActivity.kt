package com.presenterpal.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview

import android.graphics.Color
import androidx.activity.SystemBarStyle
import androidx.compose.material3.MaterialTheme
import com.presenterpal.app.harness.WidgetHarness

import android.view.KeyEvent
import com.presenterpal.app.events.VolumeEvent
import com.presenterpal.app.events.VolumeEventBus

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        val credentialStore = AndroidCredentialStore(applicationContext)

        setContent {
            App(credentialStore)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> {
                VolumeEventBus.sendEvent(VolumeEvent.UP)
                true
            }
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                VolumeEventBus.sendEvent(VolumeEvent.DOWN)
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    MaterialTheme { WidgetHarness() }
}
