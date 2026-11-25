package com.presenterpal.app

import android.Manifest
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.presenterpal.app.events.HardwareVolumeButtonSource
import com.presenterpal.app.pairing.CredentialStore

/** Standalone debug entry point for the loopback relay, with no saved production pairing. */
class LiveCaptionsActivity : ComponentActivity() {
    private val buttons = HardwareVolumeButtonSource()
    private val credentials = object : CredentialStore {
        private var saved: String? = null
        override fun read() = saved
        override fun write(value: String): Boolean { saved = value; return true }
        override fun clear(): Boolean { saved = null; return true }
    }
    private lateinit var captions: AndroidCaptionInput
    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        captions.onPermissionResult(granted)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        captions = AndroidCaptionInput(this) { microphone.launch(Manifest.permission.RECORD_AUDIO) }
        enableEdgeToEdge()
        setContent {
            App(credentials, buttons, captions, backendUrl = "http://127.0.0.1:8080") { dark ->
                val bars = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                    else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
        }
    }

    override fun onStop() {
        captions.stop()
        super.onStop()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean =
        buttons.handleVolumeKey(keyCode) || super.onKeyDown(keyCode, event)

    override fun onDestroy() {
        captions.stop()
        super.onDestroy()
    }
}
