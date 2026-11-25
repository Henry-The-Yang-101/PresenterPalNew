package com.presenterpal.app.pairing

import com.presenterpal.app.notes.DeckNotes
import com.presenterpal.app.previews.ObservedSlide
import com.presenterpal.app.widgets.pacingtimer.PresentationStopwatch
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.time.Clock
import kotlin.time.TimeMark
import kotlin.time.TimeSource

enum class PairingPhase { ENTER_CODE, REQUESTING, CONNECTING, WAITING_APPROVAL, PRESENTING, RECONNECTING, BACKGROUNDED }

data class PairingState(
    val phase: PairingPhase = PairingPhase.ENTER_CODE,
    val matchingPhrase: String = "",
    val presentationOpen: Boolean = false,
    val desktopConnected: Boolean = false,
    val presentationStarted: Boolean = false,
    val captionsSupported: Boolean = false,
    val captionInstanceId: String? = null,
    val stopwatch: PresentationStopwatch = PresentationStopwatch(),
    val observedSlide: ObservedSlide? = null,
    // Display-only history. It never authorizes commands or keeps the stopwatch running.
    val lastObservedSlide: ObservedSlide? = null,
    val lastPresentationStarted: Boolean = false,
    val awaitingPresentationState: Boolean = false,
    val reconnectAttempting: Boolean = false,
    val pendingSlideId: String? = null,
    val message: String = "",
    val storageWarning: String = "",
    val busy: Boolean = false,
    val hasCredential: Boolean = false,
    val penTarget: PenTarget? = null,
) {
    val connectionInterrupted: Boolean get() = presentationOpen &&
        (phase != PairingPhase.PRESENTING || !desktopConnected || awaitingPresentationState)
    val displayObservedSlide: ObservedSlide? get() = observedSlide ?: lastObservedSlide.takeIf { connectionInterrupted }
    val displayPresenting: Boolean get() = presentationStarted || (connectionInterrupted && lastPresentationStarted)
}

/** Owns one phone pair. Calls run on the UI dispatcher; socket tasks never log tokens. */
class PairingController(
    private val scope: CoroutineScope,
    private val backend: PhoneBackend,
    private val store: CredentialStore,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val heartbeatMillis: Long = 20_000,
    private val reconnectMillis: Long = 300_000,
    private val stopwatchMarkNow: () -> TimeMark = TimeSource.Monotonic::markNow,
) {
    private val mutableState = MutableStateFlow(PairingState())
    val state = mutableState.asStateFlow()
    val slidePreviews = backend.slidePreviews
    private val deckNotes = MutableStateFlow(DeckNotes())
    val speakerNotes = deckNotes.asStateFlow()
    private var credential: PhoneCredential? = null
    private var foreground = false
    private var task: Job? = null
    private var generation = 0
    private var jumpRequest = 0L
    private var activeSocket: PhoneSocket? = null
    private var connectionScope: CoroutineScope? = null
    private data class PresentationCursor(val instanceId: String, val seq: Long, val isState: Boolean)
    private var presentationCursor: PresentationCursor? = null
    private val retiredPresentationInstances = linkedSetOf<String>()

    private fun canSend(socket: PhoneSocket, id: Int) = foreground && id == generation && activeSocket === socket &&
        credential?.approved == true && state.value.phase == PairingPhase.PRESENTING &&
        state.value.desktopConnected && !state.value.busy && !state.value.awaitingPresentationState

    /** Send once on the current approved connection. Never retain taps for a reconnect. */
    fun navigate(command: PhoneSlideCommand) {
        val socket = activeSocket ?: return
        val sender = connectionScope ?: return
        val id = generation
        if (!canSend(socket, id)) return
        sender.launch {
            if (!canSend(socket, id)) return@launch
            try {
                socket.navigate(command)
            } catch (error: CancellationException) { throw error }
            catch (_: Exception) {
                if (id == generation) update { copy(message = "Could not send the slide command. It will not be retried automatically.") }
            }
        }
    }

    fun jump(deckId: String, slideId: String) {
        val socket = activeSocket ?: return
        val sender = connectionScope ?: return
        val id = generation
        fun valid() = canSend(socket, id) && state.value.presentationStarted &&
            slidePreviews.value.deckId == deckId && slidePreviews.value.slides.any { it.slideId == slideId }
        if (!valid()) return
        val request = ++jumpRequest
        update { copy(pendingSlideId = slideId) }
        sender.launch {
            if (!valid()) return@launch
            try {
                socket.jump(SlideTarget(deckId, slideId))
                delay(3000)
                if (request == jumpRequest && id == generation && state.value.pendingSlideId == slideId) {
                    update { copy(pendingSlideId = null, message = "Slide change wasn't confirmed. Tap the slide to try again.") }
                }
            }
            catch (error: CancellationException) { throw error }
            catch (_: Exception) {
                if (id == generation && request == jumpRequest) update { copy(pendingSlideId = null, message = "Could not select the slide. Tap it again to retry.") }
            }
        }
    }

    /** Pointer updates repeat while the laser is on, so a failed or skipped one is simply superseded. */
    fun pointer(update: PointerUpdate) {
        val socket = activeSocket ?: return
        val sender = connectionScope ?: return
        val id = generation
        if (!canSend(socket, id)) return
        sender.launch {
            if (!canSend(socket, id)) return@launch
            try { socket.pointer(update) }
            catch (error: CancellationException) { throw error }
            catch (_: Exception) { /* The next update replaces this one. */ }
        }
    }

    suspend fun caption(instanceId: String, text: String) {
        val socket = activeSocket ?: return
        val current = state.value
        if (!canSend(socket, generation) || !current.captionsSupported || !current.presentationStarted ||
            current.captionInstanceId != instanceId) return
        try { socket.caption(CaptionUpdate(instanceId, text)) }
        catch (error: CancellationException) { throw error }
        catch (_: Exception) { /* Captions expire on the desktop when updates stop. */ }
    }

    suspend fun movePen(target: PenTarget, x: Double, y: Double, strokeId: String?, color: String? = null) {
        sendPen(PenCommand.UPDATE, target, PenInput(target.instanceId, target.slideId, x, y, strokeId,
            color = color.takeIf { target.colorSupported }))
    }

    fun stopPen(target: PenTarget) {
        connectionScope?.launch { sendPen(PenCommand.STOP, target, PenInput(target.instanceId, target.slideId)) }
    }

    fun erasePen(target: PenTarget) {
        connectionScope?.launch { sendPen(PenCommand.ERASE, target, PenInput(target.instanceId, target.slideId)) }
    }

    fun undoPen(target: PenTarget) {
        connectionScope?.launch { sendPen(PenCommand.UNDO, target, PenInput(target.instanceId, target.slideId)) }
    }

    private suspend fun sendPen(command: PenCommand, target: PenTarget, input: PenInput) {
        val socket = activeSocket ?: return
        val id = generation
        if (!canSend(socket, id) || state.value.penTarget != target) return
        try { socket.pen(command, input) }
        catch (error: CancellationException) { throw error }
        catch (_: Exception) {
            if (command == PenCommand.ERASE && id == generation) update { copy(message = "Could not erase the ink. Tap Erase all to try again.") }
            if (command == PenCommand.UNDO && id == generation) update { copy(message = "Could not undo the ink. Tap Undo to try again.") }
        }
    }

    init {
        val saved = runCatching { store.read() }.getOrNull()
        if (saved != null) {
            credential = runCatching { pairingJson.decodeFromString<PhoneCredential>(saved) }.getOrNull()
                ?.takeIf { it.phoneToken.isNotBlank() && it.sessionId.isNotBlank() }
            if (credential == null) store.clear()
            else update { copy(phase = PairingPhase.CONNECTING, hasCredential = true, matchingPhrase = credential!!.matchingPhrase) }
        }
    }

    private fun update(change: PairingState.() -> PairingState) {
        val next = state.value.change()
        // Apply every lifecycle transition here, even when Compose is not rendering a widget.
        mutableState.value = next.copy(
            stopwatch = next.stopwatch.followSlideshow(next.presentationStarted, stopwatchMarkNow),
            penTarget = next.penTarget.takeIf { next.presentationStarted && next.observedSlide != null },
            pendingSlideId = next.pendingSlideId.takeIf { next.presentationStarted && !next.connectionInterrupted &&
                next.observedSlide?.slideId != it },
        )
    }

    fun resetStopwatch() { update { copy(stopwatch = stopwatch.reset(stopwatchMarkNow)) } }

    fun dismissMessage() { update { copy(message = "") } }

    fun setForeground(active: Boolean) {
        if (active == foreground) return
        foreground = active
        if (!active) {
            generation++
            task?.cancel()
            update { copy(phase = if (credential != null) PairingPhase.BACKGROUNDED else PairingPhase.ENTER_CODE,
                desktopConnected = false, presentationStarted = false, observedSlide = null, busy = false,
                awaitingPresentationState = lastPresentationStarted, reconnectAttempting = false,
                message = if (credential != null) "Connection paused while the app is in the background." else message) }
        } else if (credential != null) reconnect()
    }

    fun pair(code: String, deviceLabel: String) {
        if (!foreground || state.value.busy || credential != null) return
        if (!code.matches(Regex("[0-9]{4}"))) {
            update { copy(message = "Enter the four-digit code shown in the Chrome extension.") }
            return
        }
        val id = ++generation
        update { copy(phase = PairingPhase.REQUESTING, busy = true, message = "") }
        task = scope.launch {
            try {
                val response = backend.requestPairing(code, deviceLabel)
                if (id != generation) return@launch
                credential = response
                saveCredential()
                update { copy(phase = PairingPhase.CONNECTING, busy = false, hasCredential = true,
                    matchingPhrase = response.matchingPhrase) }
                runConnection(id)
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                if (id == generation && credential == null) {
                    update { copy(phase = PairingPhase.ENTER_CODE, busy = false,
                        message = (error as? PairingFailure)?.displayMessage ?: "Could not reach Presenter Pal. Check your connection and try again.") }
                }
            }
        }
    }

    fun reconnect() {
        if (!foreground || credential == null || state.value.busy) return
        val old = task
        old?.cancel()
        val id = ++generation
        task = scope.launch {
            old?.join() // Close the previous socket before using the same credential.
            if (id == generation) runConnection(id)
        }
    }

    private suspend fun runConnection(id: Int) {
        var attempt = 0
        var retryDeadline: Long? = null
        while (foreground && id == generation && credential != null) {
            presentationCursor = null
            retiredPresentationInstances.clear()
            update { copy(phase = if (attempt == 0) PairingPhase.CONNECTING else PairingPhase.RECONNECTING,
                reconnectAttempting = true, awaitingPresentationState = lastPresentationStarted,
                desktopConnected = false, presentationStarted = false, observedSlide = null,
                message = if (attempt == 0) "Connecting to your presentation…" else "Reconnecting to your presentation…") }
            var socket: PhoneSocket? = null
            try {
                socket = backend.connect(credential!!)
                val ready = withTimeout(10_000) { socket.receive() }
                    ?: throw PairingFailure("Connection closed before authentication.")
                handleEvent(ready, id, requireReady = true)
                retryDeadline = null
                attempt = 0
                coroutineScope {
                    activeSocket = socket
                    connectionScope = this
                    var lastAck = now()
                    val heartbeat = launch {
                        while (isActive) {
                            delay(heartbeatMillis)
                            if (now() - lastAck > heartbeatMillis * 2) throw PairingFailure("Connection stopped responding.")
                            socket.heartbeat()
                        }
                    }
                    try {
                        while (isActive) {
                            val event = socket.receive() ?: throw PairingFailure("Connection closed.")
                            if (event.type == "heartbeat.ack") lastAck = now()
                            handleEvent(event, id)
                        }
                    } finally { heartbeat.cancel() }
                }
            } catch (error: Exception) {
                if (error is CancellationException && !currentCoroutineContext().isActive) throw error
                if (id != generation) return
                if (error is PairingFailure && error.terminal) {
                    forget(error.displayMessage)
                    return
                }
                update { copy(phase = PairingPhase.RECONNECTING, desktopConnected = false, presentationStarted = false, observedSlide = null,
                    reconnectAttempting = true, awaitingPresentationState = lastPresentationStarted,
                    message = "Connection lost. Reconnecting…") }
                if (retryDeadline == null) retryDeadline = now() + reconnectMillis
            } finally {
                if (activeSocket === socket) { activeSocket = null; connectionScope = null }
                withContext(NonCancellable) { withTimeoutOrNull(2_000) { runCatching { socket?.close() } } }
            }
            if (now() >= requireNotNull(retryDeadline)) {
                update { copy(reconnectAttempting = false, message = "Could not reconnect. Retry, or pair with a new code.") }
                return
            }
            delay(minOf(1_000L * (1L shl minOf(attempt++, 4)), 10_000L))
        }
    }

    private fun handleEvent(event: PhoneEvent, id: Int, requireReady: Boolean = false) {
        if (id != generation) return
        val current = credential ?: return
        if (event.v != 1 || (event.payload.sessionId != null && event.payload.sessionId != current.sessionId)) {
            throw PairingFailure("Unexpected server response. Pair again.", terminal = true)
        }
        val payload = event.payload
        if (requireReady && event.type !in listOf("connection.ready", "connection.error")) {
            throw PairingFailure("Expected an authentication response.", terminal = true)
        }
        when (event.type) {
            "connection.error" -> {
                if (payload.error == "already_connected") throw PairingFailure("Previous connection is still closing.")
                throw PairingFailure(when (payload.error) {
                    "invalid_token", "session_ended" -> "Your pairing expired or ended. Get a new code from the extension."
                    else -> "The connection was rejected. Pair again with a new code."
                }, terminal = true)
            }
            "connection.ready" -> {
                if (payload.sessionId != current.sessionId || payload.role != "phone" || payload.state !in listOf("pending", "approved")) {
                    throw PairingFailure("Unexpected authentication response. Pair again.", terminal = true)
                }
                update { copy(captionsSupported = payload.capabilities?.contains("captions.v1") == true) }
                if (payload.state == "approved") approve()
                else {
                    // A saved approval flag never authorizes the UI on a cold start.
                    credential = current.copy(approved = false)
                    saveCredential()
                    update { copy(phase = PairingPhase.WAITING_APPROVAL, presentationOpen = false,
                        desktopConnected = false, presentationStarted = false, observedSlide = null, message = "Waiting for approval") }
                }
            }
            "pairing.approved" -> approve()
            "peer.status" -> update { copy(desktopConnected = payload.peerConnected == true,
                awaitingPresentationState = awaitingPresentationState || (payload.peerConnected != true && lastPresentationStarted),
                presentationStarted = presentationStarted && payload.peerConnected == true,
                observedSlide = observedSlide.takeIf { payload.peerConnected == true },
                message = if (payload.peerConnected == true) "" else "Desktop disconnected. Waiting for it to return…") }
            "presentation.start", "presentation.stop", "presentation.state" -> observePresentation(event)
            "command.error" -> update { copy(pendingSlideId = null, message = when (payload.error) {
                "desktop_offline" -> "Desktop disconnected. The slide command was not delivered."
                "stale_slide" -> "That slide is no longer in the current deck. Wait for previews to refresh."
                "desktop_busy" -> "Desktop could not receive the slide command. Try again when it reconnects."
                "stale_pen_target" -> "The slide changed before the pen action could be applied."
                "pen_unavailable" -> "Could not apply the pen action. Try again when the desktop is connected."
                else -> "The slide command could not be delivered."
            }) }
            "notes.update" -> if (payload.deckId != null && payload.notes != null) deckNotes.value = DeckNotes(payload.deckId, payload.notes)
            "pairing.rejected" -> throw PairingFailure("The desktop rejected this phone. Enter a code to try again.", terminal = true)
            "pairing.expired" -> throw PairingFailure("Approval timed out. Get a code from the extension and try again.", terminal = true)
            "session.ended" -> throw PairingFailure(when (payload.reason) {
                "reconnect_expired" -> "A device was disconnected for too long. Pair again with a new code."
                "server_shutdown" -> "The backend restarted. Pair again with a new code."
                else -> "Your presentation session ended. Pair again with a new code."
            }, terminal = true)
            else -> if (requireReady) throw PairingFailure("Expected an authentication response.", terminal = true)
        }
    }

    private fun observePresentation(event: PhoneEvent) {
        if (credential?.approved != true || state.value.phase != PairingPhase.PRESENTING) return
        val payload = event.payload
        if (payload.sessionId != credential?.sessionId) return
        val instance = payload.instanceId ?: return
        val seq = payload.seq ?: return
        val ids = Regex("[A-Za-z0-9_.-]{1,160}")
        if (!ids.matches(instance) || !ids.matches(payload.deckId ?: "") || seq !in 1..9_007_199_254_740_991L) return
        val mode = when (event.type) {
            "presentation.start" -> "presenting"
            "presentation.stop" -> "idle"
            else -> payload.mode?.takeIf { it == "presenting" || it == "idle" } ?: return
        }
        val isState = event.type == "presentation.state"
        val previous = presentationCursor
        if (instance in retiredPresentationInstances) return
        if (previous?.instanceId == instance && (seq < previous.seq ||
                (seq == previous.seq && (previous.isState || !isState)))) return
        if (previous != null && previous.instanceId != instance) {
            // A delayed stop from an old run cannot stop a newer presentation.
            if (event.type == "presentation.stop") return
            retiredPresentationInstances += previous.instanceId
            if (retiredPresentationInstances.size > 32) retiredPresentationInstances.remove(retiredPresentationInstances.first())
        }
        presentationCursor = PresentationCursor(instance, seq, isState)
        update { copy(presentationStarted = mode == "presenting" && desktopConnected,
            captionInstanceId = instance.takeIf { mode == "presenting" && desktopConnected },
            lastPresentationStarted = mode == "presenting" && desktopConnected,
            awaitingPresentationState = mode == "presenting" && !isState && awaitingPresentationState,
            lastObservedSlide = if (mode != "presenting") null else if (isState && desktopConnected)
                ObservedSlide(payload.deckId!!, payload.slideId, payload.nextSlideId) else lastObservedSlide,
            observedSlide = if (mode == "presenting" && desktopConnected) {
                if (isState) ObservedSlide(payload.deckId!!, payload.slideId, payload.nextSlideId) else null
            } else null,
            penTarget = payload.slideId?.takeIf {
                isState && mode == "presenting" && desktopConnected && payload.penSupported == true && ids.matches(it)
            }?.let { PenTarget(instance, it, colorSupported = payload.penColorSupported == true) }) }
    }

    private fun approve() {
        credential = credential?.copy(approved = true)
        saveCredential()
        update { copy(phase = PairingPhase.PRESENTING, presentationOpen = true, message = "", busy = false, reconnectAttempting = false) }
    }

    private fun saveCredential() {
        val current = credential ?: return
        if (!runCatching { store.write(pairingJson.encodeToString(current)) }.getOrDefault(false)) {
            update { copy(storageWarning = "Pairing could not be saved on this phone. Reopening the app may require a new code.") }
        }
    }

    /** Cancels a pending request locally; backend expires it. Approved pairs end via HTTP. */
    fun leave() {
        if (state.value.busy) return
        val current = credential
        val old = task
        old?.cancel()
        val id = ++generation
        update { copy(busy = true) }
        task = scope.launch {
            old?.join()
            try {
                if (current?.approved == true) backend.end(current)
                if (id == generation) forget("")
            } catch (error: CancellationException) { throw error }
            catch (_: Exception) {
                if (id == generation) {
                    update { copy(busy = false, phase = PairingPhase.RECONNECTING,
                        desktopConnected = false, presentationStarted = false, observedSlide = null,
                        message = "Could not end the session. Reconnect and try again, or forget this pairing on this phone.") }
                }
            }
        }
    }

    fun forgetLocally() {
        generation++
        task?.cancel()
        task = null
        forget("Pairing removed from this phone. The desktop session may remain until it expires.")
    }

    private fun forget(message: String) {
        credential = null
        backend.clearSlidePreviews()
        deckNotes.value = DeckNotes()
        val cleared = runCatching { store.clear() }.getOrDefault(false)
        mutableState.value = PairingState(message = message,
            storageWarning = if (cleared) "" else "Saved pairing could not be removed. Close the session in Chrome before restarting the app.")
    }

    fun dispose() { generation++; task?.cancel(); backend.close() }
}
