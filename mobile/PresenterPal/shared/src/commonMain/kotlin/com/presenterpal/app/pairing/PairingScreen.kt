package com.presenterpal.app.pairing

import com.presenterpal.app.ui.PresenterTextButton
import com.presenterpal.app.events.VolumeButtonSource
import com.presenterpal.app.events.BindVolumeButtons

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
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
    var helpExpanded by rememberSaveable { mutableStateOf(false) }
    var forgetConfirmation by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val canPair = state.phase == PairingPhase.ENTER_CODE && !state.busy
    val canSubmit = canPair && code.length == PairingCodeLength
    val waitingForApproval = state.phase == PairingPhase.WAITING_APPROVAL
    val reconnecting = state.phase == PairingPhase.RECONNECTING
    val introduction = when {
        !state.hasCredential -> "Open Presenter Pal in the Google Slides toolbar on your computer."
        waitingForApproval -> "Match this phrase with the one in Chrome, then approve your phone there."
        else -> null
    }

    fun submitCode() {
        if (canSubmit) {
            focusManager.clearFocus()
            onPair(code)
        }
    }

    Column(
        Modifier.fillMaxSize().presenterBackdrop().safeDrawingPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(vertical = 20.dp)) {
            Text(
                "Presenter Pal",
                color = PresenterInk,
                style = typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.35).sp),
            )
            HorizontalDivider(Modifier.padding(top = 13.dp, bottom = 30.dp), color = colors.outlineVariant)
            Text(
                text = when {
                    !state.hasCredential -> "Connect to\nyour slides"
                    waitingForApproval -> "Check your\ncomputer"
                    reconnecting -> "Reconnect to\nyour slides"
                    else -> "Connecting"
                },
                modifier = Modifier.semantics { heading() },
                color = PresenterInk,
                style = typography.headlineLarge.copy(
                    fontSize = 38.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1.4).sp,
                ),
            )
            if (introduction != null) {
                Text(
                    introduction, Modifier.padding(top = 12.dp).widthIn(max = 272.dp),
                    color = colors.onSurfaceVariant, style = typography.bodyLarge.copy(letterSpacing = 0.sp),
                )
            }
            if (state.hasCredential) {
                if (waitingForApproval && state.matchingPhrase.isNotEmpty()) {
                    PresenterPanel(Modifier.fillMaxWidth().padding(top = 24.dp), contentAlignment = Alignment.CenterStart) {
                        Column(Modifier.padding(horizontal = 15.dp, vertical = 13.dp)) {
                            Text("Matching phrase", color = colors.onSurfaceVariant, style = typography.bodySmall)
                            Text(
                                state.matchingPhrase, Modifier.padding(top = 3.dp), color = PresenterInk,
                                style = typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                            )
                        }
                    }
                } else if (state.phase == PairingPhase.CONNECTING || reconnecting) {
                    CircularProgressIndicator(Modifier.padding(top = 24.dp).size(24.dp), strokeWidth = 2.dp)
                }
            } else {
                PairingCodeField(code, onCodeChange = { code = it }, enabled = canPair, onSubmit = ::submitCode)
                Button(
                    onClick = ::submitCode, shape = PanelShape, enabled = canSubmit,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        disabledContainerColor = colors.surfaceVariant, disabledContentColor = colors.onSurfaceVariant,
                    ),
                ) {
                    Text(if (state.busy) "Connecting…" else "Connect", fontWeight = FontWeight.SemiBold)
                }
            }

            if (state.message.isNotEmpty()) {
                Text(
                    state.message, Modifier.padding(top = 14.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    color = colors.onSurfaceVariant, style = typography.bodyMedium,
                )
            }
            if (state.storageWarning.isNotEmpty()) {
                Text(state.storageWarning, Modifier.padding(top = 8.dp), color = colors.onSurfaceVariant, style = typography.bodyMedium)
            }

            Spacer(Modifier.height(8.dp))
            if (reconnecting) {
                PresenterTextButton(onClick = onRetry, enabled = !state.busy) { Text("Retry connection") }
                PresenterTextButton(onClick = { forgetConfirmation = true }, enabled = !state.busy) { Text("Use another code") }
            } else if (state.hasCredential) {
                PresenterTextButton(onClick = onCancel, enabled = !state.busy) { Text("Cancel pairing") }
            } else {
                TextButton(
                    onClick = { helpExpanded = !helpExpanded },
                    modifier = Modifier.semantics { stateDescription = if (helpExpanded) "Expanded" else "Collapsed" },
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.secondary),
                ) {
                    Icon(if (helpExpanded) Lucide.ChevronDown else Lucide.ChevronRight, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Don’t see Presenter Pal?", fontWeight = FontWeight.SemiBold)
                }
                if (helpExpanded) {
                    Text(
                        "Install the Presenter Pal extension in Chrome, then reload your Google Slides tab.",
                        color = colors.onSurfaceVariant, style = typography.bodyMedium,
                    )
                }
            }
        }
    }
    if (forgetConfirmation) AlertDialog(onDismissRequest = { forgetConfirmation = false },
        title = { Text("Forget this pairing?") },
        text = { Text("This removes pairing from this phone. The desktop session may remain until it expires.") },
        confirmButton = { PresenterTextButton(onClick = { forgetConfirmation = false; code = ""; onForget() }) { Text("Forget pairing") } },
        dismissButton = { PresenterTextButton(onClick = { forgetConfirmation = false }) { Text("Keep pairing") } })
}

private const val PairingCodeLength = 4

@Composable
private fun PairingCodeField(code: String, onCodeChange: (String) -> Unit, enabled: Boolean, onSubmit: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val digitStyle = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum", letterSpacing = 0.sp)
    Text(
        "Four-digit code", Modifier.padding(top = 24.dp, bottom = 8.dp).clearAndSetSemantics {},
        color = PresenterInk, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    )
    BasicTextField(
        value = code,
        onValueChange = { onCodeChange(it.filter { char -> char in '0'..'9' }.take(PairingCodeLength)) },
        modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = "Four-digit code" },
        enabled = enabled,
        singleLine = true,
        textStyle = digitStyle.copy(color = Color.Transparent),
        cursorBrush = SolidColor(Color.Transparent),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onSubmit() }),
        decorationBox = { innerTextField ->
            Box(contentAlignment = Alignment.CenterStart) {
                innerTextField()
                // One editor handles the keyboard, selection, and paste. The slots render its value.
                Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(PairingCodeLength) { index ->
                        val digit = code.getOrNull(index)
                        val active = focused && enabled && index == code.length.coerceAtMost(PairingCodeLength - 1)
                        Box(
                            Modifier.weight(1f).heightIn(min = 54.dp).background(colors.surface, PanelShape)
                                .border(if (active) 2.dp else 1.dp, if (active) colors.secondary else colors.outline, PanelShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                digit?.toString() ?: "–",
                                color = if (digit != null) PresenterInk else colors.onSurfaceVariant,
                                style = digitStyle.copy(fontWeight = if (digit != null) FontWeight.SemiBold else FontWeight.Normal),
                            )
                        }
                    }
                }
            }
        },
    )
}
