package com.presenterpal.app

import android.os.Bundle
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.presenterpal.app.captions.CaptionListener
import com.presenterpal.app.captions.CaptionSource
import com.presenterpal.app.captions.rememberCaptionControls
import com.presenterpal.app.events.HardwareVolumeButtonSource
import com.presenterpal.app.layout.PresentationWorkspace
import com.presenterpal.app.settings.LocalSettings
import com.presenterpal.app.settings.SettingsController
import com.presenterpal.app.ui.PresenterTheme
import com.presenterpal.app.ui.presenterBackdrop

class CaptionPreviewActivity : ComponentActivity() {
    private val settings = SettingsController()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT))
        setContent {
            val buttons = remember { HardwareVolumeButtonSource() }
            var sample by remember { mutableStateOf("") }
            val captions = rememberCaptionControls(
                PreviewCaptionSource, "preview", enabled = true,
                send = { _, text -> sample = text },
                onError = { sample = it },
            )
            PresenterTheme(dark = true) {
                CompositionLocalProvider(LocalSettings provides settings) {
                    Column(Modifier.fillMaxSize().presenterBackdrop().safeDrawingPadding()) {
                        PresentationWorkspace(
                            onEndSession = { finish() },
                            canEndSession = true,
                            volumeButtons = buttons,
                            presenting = true,
                            captions = captions,
                            status = {
                                Column {
                                    Text("Captions preview", color = MaterialTheme.colorScheme.onSurface,
                                        style = MaterialTheme.typography.titleMedium)
                                    Text("Simulated slideshow", color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall)
                                    if (sample.isNotEmpty()) Text("Sample: $sample",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall)
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        settings.close()
        super.onDestroy()
    }
}

private object PreviewCaptionSource : CaptionSource {
    override fun isAvailable() = true
    override fun start(listener: CaptionListener) {
        listener.onListening()
        listener.onText("Welcome to the presentation.", isFinal = true)
    }
    override fun stop() = Unit
}
