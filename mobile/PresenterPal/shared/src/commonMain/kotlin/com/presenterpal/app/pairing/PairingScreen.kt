package com.presenterpal.app.pairing

import com.presenterpal.app.events.VolumeButtonSource
import com.presenterpal.app.events.BindVolumeButtons

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.presenterpal.app.getPlatform
import com.presenterpal.app.layout.PresentationWorkspace
import com.presenterpal.app.notes.LocalSpeakerNotes
import com.presenterpal.app.notes.SpeakerNotes
import com.presenterpal.app.previews.LocalSlidePreviews
import com.presenterpal.app.previews.SlidePreviews
import com.presenterpal.app.settings.LocalSettings
import com.presenterpal.app.ui.GlassInk
import com.presenterpal.app.ui.GlassPanel
import com.presenterpal.app.ui.glassBackdrop
import com.presenterpal.app.ui.toHex
import com.presenterpal.app.widgets.core.LocalPenControls
import com.presenterpal.app.widgets.core.LocalPointerControls
import com.presenterpal.app.widgets.core.LocalSlideControls
import com.presenterpal.app.widgets.core.PenControls
import com.presenterpal.app.widgets.core.PointerControls
import com.presenterpal.app.widgets.core.SlideControls
import com.presenterpal.app.widgets.pacingtimer.LocalStopwatchControls
import com.presenterpal.app.widgets.pacingtimer.StopwatchControls

@Composable
expect fun KeepScreenAwake(enabled: Boolean)

@Composable
fun PairingGate(store: CredentialStore, volumeButtons: VolumeButtonSource) {
    val model = viewModel { PairingViewModel(store) }
    val controller = model.controller
    val state by controller.state.collectAsState()
    val previewDeck by controller.slidePreviews.collectAsState()
    val deckNotes by controller.speakerNotes.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var interactive by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }
    DisposableEffect(lifecycle, controller) {
        fun updateVisibility() {
            visible = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            interactive = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            controller.setForeground(visible)
        }
        val observer = LifecycleEventObserver { _, _ -> updateVisibility() }
        lifecycle.addObserver(observer)
        updateVisibility()
        onDispose { lifecycle.removeObserver(observer); controller.setForeground(false) }
    }
    KeepScreenAwake(state.presentationOpen && visible)
    val slideControls = SlideControls(
        enabled = interactive && state.presentationOpen && state.phase == PairingPhase.PRESENTING && state.desktopConnected && !state.busy,
        next = { controller.navigate(PhoneSlideCommand.NEXT) },
        previous = { controller.navigate(PhoneSlideCommand.PREVIOUS) },
        jump = controller::jump,
    )
    BindVolumeButtons(volumeButtons, slideControls)
    val pointerControls = PointerControls(
        enabled = slideControls.enabled && state.presentationStarted,
        send = { x, y, color, size -> controller.pointer(PointerUpdate(x.toDouble(), y.toDouble(), color.toHex(), size)) },
    )
    val penControls = PenControls(
        target = state.penTarget.takeIf { pointerControls.enabled },
        move = { target, x, y, strokeId, color -> controller.movePen(target, x, y, strokeId, color.toHex()) },
        erase = controller::erasePen, undo = controller::undoPen, stop = controller::stopPen,
    )

    if (state.presentationOpen) {
        Column(Modifier.fillMaxSize().glassBackdrop().safeDrawingPadding()) {
            CompositionLocalProvider(LocalSlideControls provides slideControls, LocalPointerControls provides pointerControls,
                LocalPenControls provides penControls,
                LocalSlidePreviews provides SlidePreviews(previewDeck, state.presentationStarted, state.observedSlide),
                LocalStopwatchControls provides StopwatchControls(state.stopwatch, controller::resetStopwatch),
                LocalSpeakerNotes provides SpeakerNotes(deckNotes, state.presentationStarted, state.observedSlide)) {
                PresentationWorkspace(onEndSession = controller::leave, canEndSession = !state.busy, status = {
                    Column(Modifier.padding(vertical = 8.dp)) {
                        Text(if (state.phase == PairingPhase.PRESENTING && state.desktopConnected) "Connected to desktop"
                            else "Connection interrupted", color = GlassInk, style = MaterialTheme.typography.titleSmall)
                        if (state.phase == PairingPhase.PRESENTING && state.desktopConnected) {
                            Text(if (state.presentationStarted) "Slideshow started" else "Slideshow not started",
                                color = GlassInk.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
                        }
                        if (state.message.isNotEmpty()) Text(state.message, color = GlassInk, style = MaterialTheme.typography.bodySmall)
                        if (state.phase == PairingPhase.RECONNECTING) {
                            TextButton(onClick = controller::reconnect, enabled = !state.busy) { Text("Retry connection") }
                            TextButton(onClick = controller::forgetLocally, enabled = !state.busy) { Text("Forget pairing") }
                        }
                        if (state.storageWarning.isNotEmpty()) Text(state.storageWarning, color = GlassInk,
                            style = MaterialTheme.typography.bodySmall)
                        val settingsWarning = LocalSettings.current.storageWarning
                        if (settingsWarning.isNotEmpty()) Text(settingsWarning, color = GlassInk,
                            style = MaterialTheme.typography.bodySmall)
                    }
                })
            }
        }
    } else {
        PairingScreen(state, onPair = { controller.pair(it, "Presenter Pal · ${getPlatform().name}") },
            onCancel = controller::leave, onRetry = controller::reconnect, onForget = controller::forgetLocally)
    }
}

@Composable
private fun PairingScreen(state: PairingState, onPair: (String) -> Unit,
    onCancel: () -> Unit, onRetry: () -> Unit, onForget: () -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    var forgetConfirmation by remember { mutableStateOf(false) }
    val canPair = state.phase == PairingPhase.ENTER_CODE && !state.busy
    Column(Modifier.fillMaxSize().glassBackdrop().safeDrawingPadding().imePadding()
        .verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Presenter Pal", color = GlassInk, style = MaterialTheme.typography.headlineLarge)
        GlassPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (state.hasCredential) "Pairing with your desktop" else "Connect to your presentation",
                    color = GlassInk, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                if (!state.hasCredential) {
                    Text("Open Presenter Pal in Google Slides on your computer, then enter its four-digit code.",
                        color = GlassInk, textAlign = TextAlign.Center)
                    OutlinedTextField(value = code, onValueChange = { value ->
                        code = value.filter { it in '0'..'9' }.take(4)
                    }, enabled = canPair, singleLine = true, label = { Text("Four-digit code") },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (canPair && code.length == 4) onPair(code) }),
                        textStyle = MaterialTheme.typography.headlineMedium.copy(color = GlassInk, textAlign = TextAlign.Center),
                        colors = OutlinedTextFieldDefaults.colors(unfocusedTextColor = GlassInk, focusedTextColor = GlassInk,
                            unfocusedLabelColor = GlassInk, focusedLabelColor = GlassInk))
                    Button(onClick = { onPair(code) }, enabled = canPair && code.length == 4,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                        Text(if (state.busy) "Connecting…" else "Connect")
                    }
                } else {
                    if (state.phase in listOf(PairingPhase.CONNECTING, PairingPhase.RECONNECTING)) CircularProgressIndicator()
                    if (state.matchingPhrase.isNotEmpty()) {
                        Text("Check that this phrase matches the extension:", color = GlassInk, textAlign = TextAlign.Center)
                        Text(state.matchingPhrase, color = GlassInk, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                    }
                    Text("Approve this phone in the Chrome extension to continue.", color = GlassInk, textAlign = TextAlign.Center)
                    if (state.phase == PairingPhase.RECONNECTING) {
                        TextButton(onClick = onRetry, enabled = !state.busy) { Text("Retry connection") }
                        TextButton(onClick = { forgetConfirmation = true }, enabled = !state.busy) { Text("Use another code") }
                    } else TextButton(onClick = onCancel, enabled = !state.busy) { Text("Cancel pairing") }
                }
                if (state.message.isNotEmpty()) Text(state.message, color = GlassInk, textAlign = TextAlign.Center)
                if (state.storageWarning.isNotEmpty()) Text(state.storageWarning, color = GlassInk, textAlign = TextAlign.Center)
            }
        }
    }
    if (forgetConfirmation) AlertDialog(onDismissRequest = { forgetConfirmation = false },
        title = { Text("Forget this pairing?") },
        text = { Text("This removes pairing from this phone. The desktop session may remain until it expires.") },
        confirmButton = { TextButton(onClick = { forgetConfirmation = false; code = ""; onForget() }) { Text("Forget pairing") } },
        dismissButton = { TextButton(onClick = { forgetConfirmation = false }) { Text("Keep pairing") } })
}
