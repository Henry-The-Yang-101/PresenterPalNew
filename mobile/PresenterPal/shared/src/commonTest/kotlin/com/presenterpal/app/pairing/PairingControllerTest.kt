package com.presenterpal.app.pairing

import com.presenterpal.app.ui.usesDarkTheme
import com.presenterpal.app.events.VolumeEvent
import com.presenterpal.app.events.handleVolume
import com.presenterpal.app.notes.SlideNotes
import com.presenterpal.app.notes.SpeakerNotes
import com.presenterpal.app.widgets.core.SlideControls
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.*
import kotlin.test.*
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PairingControllerTest {
    private val pending = PhoneCredential("session", "request", "secret-phone-token", "grove-ocean-sky", 300_000)

    private class MemoryStore(var value: String? = null, var writable: Boolean = true) : CredentialStore {
        override fun read() = value
        override fun write(value: String): Boolean { if (writable) this.value = value; return writable }
        override fun clear(): Boolean { if (writable) value = null; return writable }
    }

    private class Socket : PhoneSocket {
        val events = Channel<PhoneEvent>(Channel.UNLIMITED)
        var closed = false
        var heartbeats = 0
        val commands = mutableListOf<PhoneSlideCommand>()
        val pointers = mutableListOf<PointerUpdate>()
        val penCommands = mutableListOf<Pair<PenCommand, PenInput>>()
        fun emit(type: String, state: String? = null, peerConnected: Boolean? = null, error: String? = null) {
            events.trySend(PhoneEvent(type, PhoneEventPayload(sessionId = "session", role = "phone",
                state = state, peerConnected = peerConnected, error = error)))
        }
        fun presentation(type: String, instance: String = "run-1", seq: Long = 1, mode: String? = null) {
            events.trySend(PhoneEvent(type, PhoneEventPayload(sessionId = "session", instanceId = instance,
                seq = seq, deckId = "deck", mode = mode)))
        }
        override suspend fun receive() = events.receiveCatching().getOrNull()
        override suspend fun heartbeat() { heartbeats++ }
        val jumps = mutableListOf<SlideTarget>()
        override suspend fun jump(target: SlideTarget) { jumps += target }
        override suspend fun navigate(command: PhoneSlideCommand) { commands += command }
        override suspend fun caption(update: CaptionUpdate) {}
        override suspend fun pointer(update: PointerUpdate) { pointers += update }
        override suspend fun pen(command: PenCommand, input: PenInput) { penCommands += command to input }
        override suspend fun close() { closed = true; events.close() }
    }

    private inner class Backend : PhoneBackend {
        val sockets = mutableListOf<Socket>()
        val tokens = mutableListOf<String>()
        val codes = mutableListOf<String>()
        var readyState: String? = "pending"
        var failure: PairingFailure? = null
        var ended = false
        override suspend fun requestPairing(code: String, deviceLabel: String): PhoneCredential {
            codes += code
            failure?.let { throw it }
            return pending
        }
        override suspend fun connect(credential: PhoneCredential): PhoneSocket {
            tokens += credential.phoneToken
            return Socket().also { sockets += it; readyState?.let { state -> it.emit("connection.ready", state) } }
        }
        override suspend fun end(credential: PhoneCredential) { ended = true }
        override fun close() {}
    }

    private fun TestScope.controller(backend: Backend, store: MemoryStore = MemoryStore()) =
        PairingController(backgroundScope, backend, store, now = { testScheduler.currentTime },
            stopwatchMarkNow = testScheduler.timeSource::markNow)

    @Test
    fun `pen commands require the observed pen capable slide and stop after a disconnect`() = runTest {
        val backend = Backend()
        val controller = controller(backend)
        controller.setForeground(true)
        controller.pair("0042", "Phone")
        runCurrent()
        val socket = backend.sockets.last()
        socket.emit("pairing.approved")
        socket.emit("peer.status", peerConnected = true)
        val target = PenTarget("run", "slide")
        val state = PhoneEventPayload(sessionId = "session", instanceId = "run", seq = 1,
            mode = "presenting", deckId = "deck", slideId = "slide")
        socket.events.send(PhoneEvent("presentation.state", state))
        runCurrent()
        controller.movePen(target, 0.5, 0.5, null)
        assertTrue(socket.penCommands.isEmpty())

        socket.events.send(PhoneEvent("presentation.state", state.copy(seq = 2, penSupported = true)))
        runCurrent()
        assertEquals(target, controller.state.value.penTarget)
        controller.movePen(target, 0.5, 0.5, "stroke", "#4A4AFF")
        controller.erasePen(target)
        controller.undoPen(target)
        controller.stopPen(target)
        runCurrent()
        assertEquals(listOf(PenCommand.UPDATE, PenCommand.ERASE, PenCommand.UNDO, PenCommand.STOP),
            socket.penCommands.map { it.first })
        assertNull(socket.penCommands.first().second.color)

        socket.events.send(PhoneEvent("presentation.state",
            state.copy(seq = 3, penSupported = true, penColorSupported = true)))
        runCurrent()
        val colorTarget = target.copy(colorSupported = true)
        assertEquals(colorTarget, controller.state.value.penTarget)
        controller.movePen(colorTarget, 0.5, 0.5, "blue-stroke", "#4A4AFF")
        assertEquals("#4A4AFF", socket.penCommands.last().second.color)

        socket.events.send(PhoneEvent("presentation.state", state.copy(seq = 4, slideId = "next", penSupported = true)))
        runCurrent()
        controller.erasePen(target)
        socket.emit("peer.status", peerConnected = false)
        runCurrent()
        assertNull(controller.state.value.penTarget)
        assertEquals(5, socket.penCommands.size)
    }

    @Test
    fun `stopwatch waits for slideshow then pauses on exit and resumes without losing partial seconds`() = runTest {
        val backend = Backend(); val controller = controller(backend)
        controller.setForeground(true); controller.pair("0042", "Phone"); runCurrent()
        val socket = backend.sockets.last()
        socket.presentation("presentation.start"); runCurrent()
        socket.emit("pairing.approved"); socket.emit("peer.status", peerConnected = true); runCurrent()
        advanceTimeBy(1500)
        assertEquals(0.seconds, controller.state.value.stopwatch.elapsed())
        assertFalse(controller.state.value.stopwatch.hasStarted)

        socket.presentation("presentation.start"); runCurrent()
        advanceTimeBy(1250)
        socket.presentation("presentation.state", mode = "presenting"); runCurrent()
        advanceTimeBy(500)
        socket.presentation("presentation.stop", seq = 2); runCurrent()
        assertEquals(1750.milliseconds, controller.state.value.stopwatch.elapsed())
        assertFalse(controller.state.value.stopwatch.isRunning)
        advanceTimeBy(5000)
        assertEquals(1750.milliseconds, controller.state.value.stopwatch.elapsed())

        socket.presentation("presentation.start", instance = "run-2"); runCurrent()
        socket.presentation("presentation.stop", instance = "run-1", seq = 99); runCurrent()
        advanceTimeBy(250)
        assertTrue(controller.state.value.stopwatch.isRunning)
        assertEquals(2.seconds, controller.state.value.stopwatch.elapsed())
    }

    @Test
    fun `reset clears elapsed time and follows current slideshow state including a new pairing`() = runTest {
        val backend = Backend(); val controller = controller(backend)
        controller.setForeground(true); controller.pair("0042", "Phone"); runCurrent()
        val socket = backend.sockets.last()
        socket.emit("pairing.approved"); socket.emit("peer.status", peerConnected = true); runCurrent()
        controller.resetStopwatch()
        advanceTimeBy(1000)
        assertEquals(0.seconds, controller.state.value.stopwatch.elapsed())
        assertFalse(controller.state.value.stopwatch.hasStarted)

        socket.presentation("presentation.start"); runCurrent()
        advanceTimeBy(2345)
        controller.resetStopwatch()
        assertTrue(controller.state.value.stopwatch.isRunning)
        assertEquals(0.seconds, controller.state.value.stopwatch.elapsed())
        advanceTimeBy(1000)
        assertEquals(1.seconds, controller.state.value.stopwatch.elapsed())
        socket.presentation("presentation.stop", seq = 2); runCurrent()
        controller.resetStopwatch()
        advanceTimeBy(1000)
        assertFalse(controller.state.value.stopwatch.isRunning)
        assertEquals(0.seconds, controller.state.value.stopwatch.elapsed())
        socket.presentation("presentation.start", seq = 3); runCurrent()
        advanceTimeBy(1000)
        assertEquals(1.seconds, controller.state.value.stopwatch.elapsed())

        controller.leave(); runCurrent()
        assertEquals(0.seconds, controller.state.value.stopwatch.elapsed())
        assertFalse(controller.state.value.stopwatch.hasStarted)
        controller.pair("0042", "Phone"); runCurrent()
        backend.sockets.last().emit("pairing.approved"); runCurrent()
        assertEquals(0.seconds, controller.state.value.stopwatch.elapsed())
        assertFalse(controller.state.value.stopwatch.isRunning)
    }

    @Test
    fun `stopwatch freezes on background or desktop disconnect and resumes from fresh state`() = runTest {
        val backend = Backend(); val controller = controller(backend)
        controller.setForeground(true); controller.pair("0042", "Phone"); runCurrent()
        val socket = backend.sockets.last()
        socket.emit("pairing.approved"); socket.emit("peer.status", peerConnected = true)
        socket.presentation("presentation.state", seq = 5, mode = "presenting"); runCurrent()
        advanceTimeBy(1000)
        controller.setForeground(false); runCurrent()
        advanceTimeBy(2000)
        assertEquals(1.seconds, controller.state.value.stopwatch.elapsed())
        assertFalse(controller.state.value.stopwatch.isRunning)
        backend.readyState = "approved"
        controller.setForeground(true); runCurrent()
        val resumed = backend.sockets.last()
        resumed.emit("peer.status", peerConnected = true)
        resumed.presentation("presentation.state", seq = 5, mode = "presenting"); runCurrent()
        advanceTimeBy(1000)
        assertEquals(2.seconds, controller.state.value.stopwatch.elapsed())
        resumed.emit("peer.status", peerConnected = false); runCurrent()
        advanceTimeBy(2000)
        assertEquals(2.seconds, controller.state.value.stopwatch.elapsed())
        assertFalse(controller.state.value.stopwatch.isRunning)
        resumed.emit("peer.status", peerConnected = true)
        resumed.presentation("presentation.state", seq = 6, mode = "presenting"); runCurrent()
        advanceTimeBy(1000)
        assertEquals(3.seconds, controller.state.value.stopwatch.elapsed())
    }

    @Test
    fun `presentation status changes only for approved observations and accepts state following start with the same sequence`() = runTest {
        val backend = Backend(); val controller = controller(backend)
        controller.setForeground(true); controller.pair("0042", "Phone"); runCurrent()
        val socket = backend.sockets.last()
        socket.presentation("presentation.start"); runCurrent()
        assertFalse(controller.state.value.presentationStarted)
        assertFalse(controller.state.value.usesDarkTheme)
        socket.emit("pairing.approved"); socket.emit("peer.status", peerConnected = true); runCurrent()
        assertFalse(controller.state.value.presentationStarted) // Being paired is not being in a slideshow.
        assertFalse(controller.state.value.usesDarkTheme)
        socket.presentation("presentation.start"); runCurrent()
        assertTrue(controller.state.value.presentationStarted)
        assertTrue(controller.state.value.usesDarkTheme)
        socket.presentation("presentation.state", mode = "presenting"); runCurrent()
        assertTrue(controller.state.value.presentationStarted)
        assertTrue(controller.state.value.usesDarkTheme)
        socket.presentation("presentation.stop", seq = 2); runCurrent()
        assertFalse(controller.state.value.presentationStarted)
        assertFalse(controller.state.value.usesDarkTheme)
        socket.presentation("presentation.state", seq = 2, mode = "idle"); runCurrent()
        socket.presentation("presentation.start", seq = 1); runCurrent()
        assertFalse(controller.state.value.presentationStarted) // An older event cannot revive a stopped run.
        assertFalse(controller.state.value.usesDarkTheme)
        socket.presentation("presentation.start", instance = "run-2"); runCurrent()
        socket.presentation("presentation.stop", instance = "run-1", seq = 99); runCurrent()
        assertTrue(controller.state.value.presentationStarted)
        assertTrue(controller.state.value.usesDarkTheme)
        socket.presentation("presentation.state", instance = "run-2", seq = 2, mode = "idle"); runCurrent()
        assertFalse(controller.state.value.presentationStarted)
        assertFalse(controller.state.value.usesDarkTheme)
    }

    @Test
    fun `reconnect restores presentation from state alone and disconnect does not leave started status`() = runTest {
        val backend = Backend(); val controller = controller(backend)
        controller.setForeground(true); controller.pair("0042", "Phone"); runCurrent()
        val socket = backend.sockets.last()
        socket.emit("pairing.approved"); socket.emit("peer.status", peerConnected = true)
        socket.presentation("presentation.state", seq = 5, mode = "presenting"); runCurrent()
        assertTrue(controller.state.value.presentationStarted)
        assertTrue(controller.state.value.usesDarkTheme)
        controller.setForeground(false); runCurrent()
        assertFalse(controller.state.value.presentationStarted)
        assertTrue(controller.state.value.usesDarkTheme) // Keep appearance while the connection is interrupted.
        assertTrue(controller.state.value.connectionInterrupted)
        backend.readyState = "approved"
        controller.setForeground(true); runCurrent()
        val resumed = backend.sockets.last()
        resumed.emit("peer.status", peerConnected = true)
        resumed.presentation("presentation.state", seq = 5, mode = "presenting"); runCurrent()
        assertTrue(controller.state.value.presentationStarted) // Replayed snapshot, no new start event.
        assertTrue(controller.state.value.usesDarkTheme)
        resumed.emit("peer.status", peerConnected = false); runCurrent()
        assertFalse(controller.state.value.presentationStarted)
        assertTrue(controller.state.value.usesDarkTheme)
        assertTrue(controller.state.value.awaitingPresentationState)
        resumed.emit("peer.status", peerConnected = true); runCurrent()
        controller.navigate(PhoneSlideCommand.NEXT); runCurrent()
        assertTrue(resumed.commands.isEmpty()) // Retained visuals do not authorize control.
        resumed.presentation("presentation.state", seq = 6, mode = "idle"); runCurrent()
        assertFalse(controller.state.value.presentationStarted)
        assertFalse(controller.state.value.usesDarkTheme)
        assertFalse(controller.state.value.connectionInterrupted)
        assertNull(controller.state.value.lastObservedSlide)
    }

    @Test
    fun `malformed lifecycle metadata does not change presentation status`() = runTest {
        val backend = Backend(); val controller = controller(backend)
        controller.setForeground(true); controller.pair("0042", "Phone"); runCurrent()
        val socket = backend.sockets.last()
        socket.emit("pairing.approved"); socket.emit("peer.status", peerConnected = true); runCurrent()
        socket.presentation("presentation.start", seq = 0)
        socket.presentation("presentation.start", instance = "../invalid")
        socket.presentation("presentation.state", mode = "unknown"); runCurrent()
        assertFalse(controller.state.value.presentationStarted)
    }

    @Test
    fun `speaker notes follow the observed slide and clear with the pairing`() = runTest {
        val backend = Backend().apply { readyState = "approved" }
        val controller = controller(backend, MemoryStore(pairingJson.encodeToString(pending.copy(approved = true))))
        controller.setForeground(true); runCurrent()
        val socket = backend.sockets.last()
        socket.emit("peer.status", peerConnected = true)
        socket.events.trySend(PhoneEvent("notes.update", PhoneEventPayload(sessionId = "session", deckId = "deck",
            notes = listOf(SlideNotes("s1", "Welcome"), SlideNotes("s2", "Thanks")))))
        socket.events.trySend(PhoneEvent("presentation.state", PhoneEventPayload(sessionId = "session",
            instanceId = "run", seq = 1, mode = "presenting", deckId = "deck", slideId = "s2")))
        runCurrent()
        val notes = SpeakerNotes(controller.speakerNotes.value, controller.state.value.presentationStarted, controller.state.value.observedSlide)
        assertEquals("Thanks", notes.current?.text)
        assertEquals(2, notes.slideNumber)
        controller.forgetLocally(); runCurrent()
        assertTrue(controller.speakerNotes.value.notes.isEmpty())
    }

    @Test
    fun `slide commands require approval and connected desktop and are never replayed`() = runTest {
        val backend = Backend(); val controller = controller(backend)
        controller.setForeground(true); controller.pair("0042", "Phone"); runCurrent()
        val socket = backend.sockets.last()
        controller.navigate(PhoneSlideCommand.NEXT); runCurrent()
        assertTrue(socket.commands.isEmpty())
        socket.emit("pairing.approved"); runCurrent()
        controller.navigate(PhoneSlideCommand.NEXT); runCurrent()
        assertTrue(socket.commands.isEmpty())
        socket.emit("peer.status", peerConnected = true); runCurrent()
        controller.navigate(PhoneSlideCommand.NEXT); controller.navigate(PhoneSlideCommand.PREVIOUS); runCurrent()
        assertEquals(listOf(PhoneSlideCommand.NEXT, PhoneSlideCommand.PREVIOUS), socket.commands)
        socket.emit("peer.status", peerConnected = false); runCurrent()
        controller.navigate(PhoneSlideCommand.NEXT); runCurrent()
        assertEquals(2, socket.commands.size)
        socket.emit("peer.status", peerConnected = true); runCurrent()
        controller.navigate(PhoneSlideCommand.NEXT)
        controller.setForeground(false); runCurrent() // Cancel a scheduled tap before it can send.
        assertEquals(2, socket.commands.size)
        backend.readyState = "approved"
        controller.setForeground(true); runCurrent()
        val resumed = backend.sockets.last()
        resumed.emit("peer.status", peerConnected = true); runCurrent()
        assertTrue(resumed.commands.isEmpty())
    }

    @Test
    fun `pointer updates follow the same gates as slide commands and are never replayed`() = runTest {
        val backend = Backend(); val controller = controller(backend)
        val update = PointerUpdate(0.5, 0.5, "#EA4D47", 22)
        controller.setForeground(true); controller.pair("0042", "Phone"); runCurrent()
        val socket = backend.sockets.last()
        controller.pointer(update); runCurrent()
        assertTrue(socket.pointers.isEmpty())
        socket.emit("pairing.approved"); runCurrent()
        controller.pointer(update); runCurrent()
        assertTrue(socket.pointers.isEmpty())
        socket.emit("peer.status", peerConnected = true); runCurrent()
        controller.pointer(update); controller.pointer(update.copy(color = "#4A4AFF")); runCurrent()
        assertEquals(listOf(update, update.copy(color = "#4A4AFF")), socket.pointers)
        socket.emit("peer.status", peerConnected = false); runCurrent()
        controller.pointer(update); runCurrent()
        assertEquals(2, socket.pointers.size)
        socket.emit("peer.status", peerConnected = true); runCurrent()
        controller.pointer(update)
        controller.setForeground(false); runCurrent() // Cancel a scheduled update before it can send.
        assertEquals(2, socket.pointers.size)
    }

    @Test
    fun `volume controls send the same socket commands as screen controls`() = runTest {
        val backend = Backend(); val controller = controller(backend)
        controller.setForeground(true); controller.pair("0042", "Phone"); runCurrent()
        val socket = backend.sockets.last()
        socket.emit("pairing.approved")
        socket.emit("peer.status", peerConnected = true); runCurrent()
        val controls = SlideControls(true,
            { controller.navigate(PhoneSlideCommand.NEXT) },
            { controller.navigate(PhoneSlideCommand.PREVIOUS) })
        controls.handleVolume(VolumeEvent.UP)
        controls.handleVolume(VolumeEvent.DOWN)
        controls.next(); controls.previous(); runCurrent()
        assertEquals(listOf(PhoneSlideCommand.NEXT, PhoneSlideCommand.PREVIOUS,
            PhoneSlideCommand.NEXT, PhoneSlideCommand.PREVIOUS), socket.commands)
        socket.emit("peer.status", peerConnected = false); runCurrent()
        controls.handleVolume(VolumeEvent.UP); runCurrent()
        assertEquals(4, socket.commands.size)
        controller.setForeground(false)
        controls.handleVolume(VolumeEvent.DOWN); runCurrent()
        assertEquals(4, socket.commands.size)
    }

    @Test
    fun `code preserves leading zeros and UI opens only after server approval`() = runTest {
        val backend = Backend(); val store = MemoryStore(); val controller = controller(backend, store)
        controller.setForeground(true)
        controller.pair("42", "Phone")
        assertTrue(backend.codes.isEmpty())
        controller.pair("0042", "Phone"); runCurrent()
        assertEquals(listOf("0042"), backend.codes)
        assertEquals(PairingPhase.WAITING_APPROVAL, controller.state.value.phase)
        assertFalse(controller.state.value.presentationOpen)
        assertEquals(pending.matchingPhrase, controller.state.value.matchingPhrase)
        backend.sockets.last().emit("pairing.approved"); runCurrent()
        backend.sockets.last().emit("peer.status", peerConnected = true); runCurrent()
        assertTrue(controller.state.value.presentationOpen)
        assertTrue(controller.state.value.desktopConnected)
        assertTrue(pairingJson.decodeFromString<PhoneCredential>(store.value!!).approved)
        controller.leave(); runCurrent()
        assertTrue(backend.ended)
        assertNull(store.value)
        assertEquals(PairingPhase.ENTER_CODE, controller.state.value.phase)
    }

    @Test
    fun `background closes socket without ending pair and foreground reuses token`() = runTest {
        val backend = Backend(); val controller = controller(backend)
        controller.setForeground(true); controller.pair("0042", "Phone"); runCurrent()
        backend.sockets.last().emit("pairing.approved"); runCurrent()
        val old = backend.sockets.last()
        controller.setForeground(false); runCurrent()
        assertTrue(old.closed)
        assertFalse(backend.ended)
        assertTrue(controller.state.value.presentationOpen)
        backend.readyState = "approved"
        controller.setForeground(true); runCurrent()
        assertEquals(listOf(pending.phoneToken, pending.phoneToken), backend.tokens)
        assertEquals(PairingPhase.PRESENTING, controller.state.value.phase)
    }

    @Test
    fun `approval while backgrounded is reconciled even past the old pending expiry`() = runTest {
        val backend = Backend(); val controller = controller(backend)
        controller.setForeground(true); controller.pair("0042", "Phone"); runCurrent()
        controller.setForeground(false); runCurrent()
        advanceTimeBy(350_000)
        backend.readyState = "approved"
        controller.setForeground(true); runCurrent()
        assertTrue(controller.state.value.presentationOpen)
        assertEquals(1, backend.codes.size) // Do not issue another HTTP pairing request.
    }

    @Test
    fun `saved approval never opens UI before fresh socket authentication`() = runTest {
        val store = MemoryStore(pairingJson.encodeToString(pending.copy(approved = true)))
        val backend = Backend().apply { readyState = null }
        val controller = controller(backend, store)
        assertFalse(controller.state.value.presentationOpen)
        controller.setForeground(true); runCurrent()
        assertFalse(controller.state.value.presentationOpen)
        backend.sockets.last().emit("connection.ready", "approved"); runCurrent()
        assertTrue(controller.state.value.presentationOpen)
    }

    @Test
    fun `rejected expired revoked or ended pairing clears storage and returns to code entry`() = runTest {
        for (event in listOf("pairing.rejected", "pairing.expired", "session.ended", "connection.error")) {
            val store = MemoryStore(); val backend = Backend(); val controller = controller(backend, store)
            controller.setForeground(true); controller.pair("0042", "Phone"); runCurrent()
            backend.sockets.last().emit(event, error = "invalid_token"); runCurrent()
            assertEquals(PairingPhase.ENTER_CODE, controller.state.value.phase, event)
            assertFalse(controller.state.value.presentationOpen, event)
            assertNull(store.value, event)
            controller.dispose()
        }
    }

    @Test
    fun `network loss preserves existing UI and reconnect never resubmits the code`() = runTest {
        val backend = Backend(); val controller = controller(backend)
        controller.setForeground(true); controller.pair("0042", "Phone"); runCurrent()
        backend.sockets.last().emit("pairing.approved"); runCurrent()
        backend.readyState = "approved"
        backend.sockets.last().close(); runCurrent()
        assertTrue(controller.state.value.presentationOpen)
        assertEquals(PairingPhase.RECONNECTING, controller.state.value.phase)
        advanceTimeBy(1_000); runCurrent()
        assertEquals(PairingPhase.PRESENTING, controller.state.value.phase)
        assertEquals(1, backend.codes.size)
        assertEquals(2, backend.tokens.size)
    }

    @Test
    fun `application heartbeat runs while foreground and pauses in background`() = runTest {
        val backend = Backend(); val controller = controller(backend)
        controller.setForeground(true); controller.pair("0042", "Phone"); runCurrent()
        val socket = backend.sockets.last()
        advanceTimeBy(20_000); runCurrent()
        assertEquals(1, socket.heartbeats)
        socket.emit("heartbeat.ack"); runCurrent()
        controller.setForeground(false); runCurrent()
        advanceTimeBy(60_000); runCurrent()
        assertEquals(1, socket.heartbeats)
    }

    @Test
    fun `desktop disconnection keeps presentation UI visible`() = runTest {
        val backend = Backend(); val controller = controller(backend)
        controller.setForeground(true); controller.pair("0042", "Phone"); runCurrent()
        backend.sockets.last().emit("pairing.approved"); runCurrent()
        backend.sockets.last().emit("peer.status", peerConnected = false); runCurrent()
        assertTrue(controller.state.value.presentationOpen)
        assertFalse(controller.state.value.desktopConnected)
        assertTrue(controller.state.value.message.contains("Desktop disconnected"))
    }

    @Test
    fun `pairing HTTP errors permit retry and local cancellation ignores late approval`() = runTest {
        val backend = Backend().apply { failure = PairingFailure("Code expired") }
        val controller = controller(backend)
        controller.setForeground(true); controller.pair("0042", "Phone"); runCurrent()
        assertEquals(PairingPhase.ENTER_CODE, controller.state.value.phase)
        assertEquals("Code expired", controller.state.value.message)
        backend.failure = null
        controller.pair("0042", "Phone"); runCurrent()
        val old = backend.sockets.last()
        controller.leave(); runCurrent()
        old.emit("pairing.approved"); runCurrent()
        assertFalse(controller.state.value.presentationOpen)
        assertFalse(backend.ended) // A pending phone cannot DELETE a backend session.
    }

    @Test
    fun `storage failure is visible and corrupt saved state is discarded`() = runTest {
        val backend = Backend(); val store = MemoryStore("bad-json")
        val controller = controller(backend, store)
        assertNull(store.value)
        store.writable = false
        controller.setForeground(true); controller.pair("0042", "Phone"); runCurrent()
        assertTrue(controller.state.value.storageWarning.isNotEmpty())
        assertEquals(PairingPhase.WAITING_APPROVAL, controller.state.value.phase)
    }

    @Test
    fun `authentication timeout reconnects without trusting saved approval`() = runTest {
        val backend = Backend().apply { readyState = null }
        val store = MemoryStore(pairingJson.encodeToString(pending.copy(approved = true)))
        val controller = controller(backend, store)
        controller.setForeground(true); runCurrent()
        advanceTimeBy(10_001); runCurrent()
        assertEquals(PairingPhase.RECONNECTING, controller.state.value.phase)
        assertFalse(controller.state.value.presentationOpen)
        assertTrue(controller.state.value.hasCredential)
        backend.readyState = "approved"
        advanceTimeBy(1_000); runCurrent()
        assertTrue(controller.state.value.presentationOpen)
        assertEquals(2, backend.tokens.size)
    }

    @Test
    fun `outage retry window starts at network failure even after a long presentation`() = runTest {
        val backend = Backend(); var wallClock = 0L
        val controller = PairingController(backgroundScope, backend, MemoryStore(), now = { wallClock })
        controller.setForeground(true); controller.pair("0042", "Phone"); runCurrent()
        backend.sockets.last().emit("pairing.approved"); runCurrent()
        wallClock = 600_000
        backend.readyState = "approved"
        backend.sockets.last().close(); runCurrent()
        advanceTimeBy(1_000); runCurrent()
        assertTrue(controller.state.value.presentationOpen)
        assertEquals(PairingPhase.PRESENTING, controller.state.value.phase)
        assertEquals(2, backend.tokens.size)
    }
}
