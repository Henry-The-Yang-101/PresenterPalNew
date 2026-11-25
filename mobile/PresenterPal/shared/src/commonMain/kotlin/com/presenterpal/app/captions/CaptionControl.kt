package com.presenterpal.app.captions

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay

/** Native microphone and recognizer. Callbacks arrive on the UI thread. */
interface CaptionSource {
    fun isAvailable(): Boolean
    fun start(listener: CaptionListener)
    fun stop()
}

interface CaptionListener {
    fun onText(text: String)
    fun onListening()
    fun onError(message: String)
}

@Composable
fun CaptionControl(
    source: CaptionSource,
    instanceId: String,
    enabled: Boolean,
    send: suspend (String, String) -> Unit,
) {
    if (!remember(source) { source.isAvailable() }) return
    key(source, instanceId) {
        val updates = remember { Channel<String>(Channel.CONFLATED) }
        val sendLatest by rememberUpdatedState(send)
        var requested by remember { mutableStateOf(false) }
        var listening by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }

        LaunchedEffect(updates) {
            for (text in updates) {
                sendLatest(instanceId, text)
                if (text.isNotEmpty()) delay(200)
            }
        }

        val capturing = enabled && requested
        LaunchedEffect(enabled) { if (!enabled) requested = false }
        DisposableEffect(capturing) {
            if (capturing) {
                source.start(object : CaptionListener {
                    override fun onText(text: String) {
                        val line = text.replace(Regex("[\\p{Cc}\\s]+"), " ").trim()
                        updates.trySend(line.takeLast(240).dropWhile { it.isLowSurrogate() })
                    }

                    override fun onListening() { listening = true }

                    override fun onError(message: String) {
                        error = message
                        requested = false
                    }
                })
            }
            onDispose {
                if (capturing) {
                    source.stop()
                    listening = false
                    updates.trySend("")
                }
            }
        }

        Column {
            TextButton(
                onClick = { error = null; requested = !requested },
                enabled = enabled,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(when {
                    listening -> "Stop live captions"
                    capturing -> "Cancel caption setup"
                    else -> "Start live captions"
                })
            }
            if (capturing) Text(
                if (listening) "Microphone on · Volume buttons paused" else "Preparing captions…",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}
