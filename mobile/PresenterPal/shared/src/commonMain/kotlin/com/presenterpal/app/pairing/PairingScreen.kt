package com.presenterpal.app.pairing

import com.presenterpal.app.ui.PresenterTextButton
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
import com.presenterpal.app.getPlatform
import com.presenterpal.app.layout.PresentationWorkspace
import com.presenterpal.app.notes.LocalSpeakerNotes
import com.presenterpal.app.notes.SpeakerNotes
import com.presenterpal.app.previews.LocalSlidePreviews
import com.presenterpal.app.previews.SlidePreviews
import com.presenterpal.app.ui.PanelShape
import com.presenterpal.app.ui.PresenterInk
import com.presenterpal.app.ui.PresenterPanel
import com.presenterpal.app.ui.presenterBackdrop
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
fun PairingGate(model: PairingViewModel, volumeButtons: VolumeButtonSource) {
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
        send = { x, y, color -> controller.pointer(PointerUpdate(x.toDouble(), y.toDouble(), color.toHex())) },
    )
    val penControls = PenControls(
        target = state.penTarget.takeIf { pointerControls.enabled },
        move = { target, x, y, strokeId, color -> controller.movePen(target, x, y, strokeId, color.toHex()) },
        erase = controller::erasePen, stop = controller::stopPen,
    )

    if (state.presentationOpen) {
        Column(Modifier.fillMaxSize().presenterBackdrop().safeDrawingPadding()) {
            CompositionLocalProvider(LocalSlideControls provides slideControls, LocalPointerControls provides pointerControls,
                LocalPenControls provides penControls,
                LocalSlidePreviews provides SlidePreviews(previewDeck, state.presentationStarted, state.observedSlide),
                LocalStopwatchControls provides StopwatchControls(state.stopwatch, controller::resetStopwatch),
                LocalSpeakerNotes provides SpeakerNotes(deckNotes, state.presentationStarted, state.observedSlide)) {
                PresentationWorkspace(onEndSession = controller::leave, canEndSession = !state.busy, status = {
                    Column(Modifier.padding(vertical = 8.dp)) {
                        Text(if (state.phase == PairingPhase.PRESENTING && state.desktopConnected) "Connected to desktop"
                            else "Connection interrupted", color = PresenterInk, style = MaterialTheme.typography.titleSmall)
                        if (state.phase == PairingPhase.PRESENTING && state.desktopConnected) {
                            Text(if (state.presentationStarted) "Slideshow started" else "Slideshow not started",
                                color = PresenterInk.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
                        }
                        if (state.message.isNotEmpty()) Text(state.message, color = PresenterInk, style = MaterialTheme.typography.bodySmall)
                        if (state.phase == PairingPhase.RECONNECTING) {
                            PresenterTextButton(onClick = controller::reconnect, enabled = !state.busy) { Text("Retry connection") }
                            PresenterTextButton(onClick = controller::forgetLocally, enabled = !state.busy) { Text("Forget pairing") }
                        }
                        if (state.storageWarning.isNotEmpty()) Text(state.storageWarning, color = PresenterInk,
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
    Column(Modifier.fillMaxSize().presenterBackdrop().safeDrawingPadding().imePadding()
        .verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Presenter Pal", color = PresenterInk, style = MaterialTheme.typography.headlineLarge)
        PresenterPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (state.hasCredential) "Pairing with your desktop" else "Connect to your presentation",
                    color = PresenterInk, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                if (!state.hasCredential) {
                    Text("Open Presenter Pal in Google Slides on your computer, then enter its four-digit code.",
                        color = PresenterInk, textAlign = TextAlign.Center)
                    OutlinedTextField(value = code, onValueChange = { value ->
                        code = value.filter { it in '0'..'9' }.take(4)
                    }, enabled = canPair, singleLine = true, shape = PanelShape, label = { Text("Four-digit code") },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (canPair && code.length == 4) onPair(code) }),
                        textStyle = MaterialTheme.typography.headlineMedium.copy(color = PresenterInk, textAlign = TextAlign.Center),
                        colors = OutlinedTextFieldDefaults.colors(unfocusedTextColor = PresenterInk, focusedTextColor = PresenterInk,
                            unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            focusedLabelColor = MaterialTheme.colorScheme.secondary,
                            focusedBorderColor = MaterialTheme.colorScheme.secondary,
                            cursorColor = MaterialTheme.colorScheme.secondary))
                    Button(onClick = { onPair(code) }, shape = PanelShape, enabled = canPair && code.length == 4,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                        Text(if (state.busy) "Connecting…" else "Connect")
                    }
                } else {
                    if (state.phase in listOf(PairingPhase.CONNECTING, PairingPhase.RECONNECTING)) CircularProgressIndicator()
                    if (state.matchingPhrase.isNotEmpty()) {
                        Text("Check that this phrase matches the extension:", color = PresenterInk, textAlign = TextAlign.Center)
                        Text(state.matchingPhrase, color = PresenterInk, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                    }
                    if (state.phase == PairingPhase.WAITING_APPROVAL && state.message.isEmpty()) {
                        Text("Approve this phone in the Chrome extension to continue.", color = PresenterInk, textAlign = TextAlign.Center)
                    }
                    if (state.phase == PairingPhase.RECONNECTING) {
                        PresenterTextButton(onClick = onRetry, enabled = !state.busy) { Text("Retry connection") }
                        PresenterTextButton(onClick = { forgetConfirmation = true }, enabled = !state.busy) { Text("Use another code") }
                    } else PresenterTextButton(onClick = onCancel, enabled = !state.busy) { Text("Cancel pairing") }
                }
                if (state.message.isNotEmpty()) Text(state.message, color = PresenterInk, textAlign = TextAlign.Center)
                if (state.storageWarning.isNotEmpty()) Text(state.storageWarning, color = PresenterInk, textAlign = TextAlign.Center)
            }
        }
    }
    if (forgetConfirmation) AlertDialog(onDismissRequest = { forgetConfirmation = false },
        title = { Text("Forget this pairing?") },
        text = { Text("This removes pairing from this phone. The desktop session may remain until it expires.") },
        confirmButton = { PresenterTextButton(onClick = { forgetConfirmation = false; code = ""; onForget() }) { Text("Forget pairing") } },
        dismissButton = { PresenterTextButton(onClick = { forgetConfirmation = false }) { Text("Keep pairing") } })
}
