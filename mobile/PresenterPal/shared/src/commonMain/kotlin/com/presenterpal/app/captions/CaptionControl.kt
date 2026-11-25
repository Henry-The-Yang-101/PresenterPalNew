package com.presenterpal.app.captions

import androidx.compose.runtime.*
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

data class CaptionControls(val label: String, val enabled: Boolean, val toggle: () -> Unit)

@Composable
fun rememberCaptionControls(
    source: CaptionSource?,
    instanceId: String?,
    enabled: Boolean,
    send: suspend (String, String) -> Unit,
    onError: (String) -> Unit,
): CaptionControls? {
    if (source == null || instanceId == null || !remember(source) { source.isAvailable() }) return null
    return key(source, instanceId) {
        val updates = remember { Channel<String>(Channel.CONFLATED) }
        val sendLatest by rememberUpdatedState(send)
        val reportError by rememberUpdatedState(onError)
        var requested by remember { mutableStateOf(false) }
        var listening by remember { mutableStateOf(false) }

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
                        requested = false
                        reportError(message)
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

        CaptionControls(
            label = when {
                listening -> "Stop live captions"
                capturing -> "Cancel caption setup"
                else -> "Start live captions"
            },
            enabled = enabled,
            toggle = { requested = !requested },
        )
    }
}
