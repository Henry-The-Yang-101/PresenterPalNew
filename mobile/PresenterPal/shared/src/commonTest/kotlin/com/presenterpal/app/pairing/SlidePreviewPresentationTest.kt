package com.presenterpal.app.pairing

import com.presenterpal.app.previews.SlidePreview
import com.presenterpal.app.previews.SlidePreviewDeck
import com.presenterpal.app.previews.SlidePreviews
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class SlidePreviewPresentationTest {
    @Test
    fun observedSocketStateDrivesPreviewsAndStaleEventsCannotMoveThem() = runTest {
        val events = Channel<PhoneEvent>(Channel.UNLIMITED)
        val credential = PhoneCredential("session", "request", "test-token", "test-phrase", 300_000)
        val jumps = mutableListOf<SlideTarget>()
        val socket = object : PhoneSocket {
            override suspend fun receive() = events.receiveCatching().getOrNull()
            override suspend fun heartbeat() {}
            override suspend fun navigate(command: PhoneSlideCommand) {}
            override suspend fun jump(target: SlideTarget) { jumps += target }
            override suspend fun caption(update: CaptionUpdate) {}
            override suspend fun pointer(update: PointerUpdate) {}
            override suspend fun pen(command: PenCommand, input: PenInput) {}
            override suspend fun close() { events.close() }
        }
        val backend = object : PhoneBackend {
            override val slidePreviews = MutableStateFlow(SlidePreviewDeck("deck",
                listOf("a", "b", "c").map { SlidePreview(it, 800, 450) }))
            override fun clearSlidePreviews() { slidePreviews.value = SlidePreviewDeck() }
            override suspend fun requestPairing(code: String, deviceLabel: String) = credential
            override suspend fun connect(credential: PhoneCredential) = socket
            override suspend fun end(credential: PhoneCredential) {}
            override fun close() {}
        }
        val store = object : CredentialStore {
            override fun read(): String? = null
            override fun write(value: String) = true
            override fun clear() = true
        }
        val controller = PairingController(backgroundScope, backend, store)
        events.send(PhoneEvent("connection.ready", PhoneEventPayload(sessionId = "session", role = "phone", state = "approved")))
        events.send(PhoneEvent("peer.status", PhoneEventPayload(sessionId = "session", peerConnected = true)))
        controller.setForeground(true); controller.pair("0042", "Phone"); runCurrent()
        fun previews() = SlidePreviews(controller.slidePreviews.value,
            controller.state.value.presentationStarted, controller.state.value.observedSlide)
        assertEquals("First slide", previews().nextLabel)
        controller.jump("deck", "b"); runCurrent(); assertTrue(jumps.isEmpty())
        events.send(PhoneEvent("presentation.start", PhoneEventPayload(sessionId = "session", instanceId = "run", seq = 1, deckId = "deck")))
        runCurrent()
        assertNull(previews().next)
        suspend fun observed(seq: Int, slideId: String) {
            events.send(pairingJson.decodeFromString<PhoneEvent>("""{"v":1,"type":"presentation.state","payload":{"sessionId":"session","instanceId":"run","seq":$seq,"deckId":"deck","mode":"presenting","slideId":"$slideId","slideNumber":2,"slideCount":3}}"""))
        }
        observed(1, "b"); runCurrent()
        assertEquals("c", previews().next?.slideId)
        controller.jump("wrong-deck", "a"); controller.jump("deck", "deleted"); runCurrent()
        assertTrue(jumps.isEmpty())
        controller.jump("deck", "a"); runCurrent()
        assertEquals(listOf(SlideTarget("deck", "a")), jumps)
        assertEquals("b", controller.state.value.observedSlide?.slideId)
        assertEquals("a", controller.state.value.pendingSlideId)

        observed(2, "a"); observed(1, "b"); runCurrent()
        assertEquals("b", previews().next?.slideId)
        assertNull(controller.state.value.pendingSlideId)
        controller.jump("deck", "c"); runCurrent()
        advanceTimeBy(1000)
        controller.jump("deck", "b"); runCurrent()
        advanceTimeBy(2000); runCurrent()
        assertEquals("b", controller.state.value.pendingSlideId) // The older request's timeout cannot clear the new one.
        advanceTimeBy(1000); runCurrent()
        assertNull(controller.state.value.pendingSlideId)
        assertTrue(controller.state.value.message.contains("wasn't confirmed"))
        controller.dismissMessage()
        events.send(PhoneEvent("peer.status", PhoneEventPayload(sessionId = "session", peerConnected = false)))
        runCurrent()
        val interrupted = controller.state.value
        assertNull(interrupted.observedSlide)
        assertEquals("a", interrupted.displayObservedSlide?.slideId)
        assertTrue(interrupted.displayPresenting)
        val retained = SlidePreviews(controller.slidePreviews.value, interrupted.displayPresenting,
            interrupted.displayObservedSlide, interrupted = true)
        assertEquals("a", retained.current?.slideId)
        assertEquals("Last shown slide", retained.currentLabel)
        events.send(PhoneEvent("peer.status", PhoneEventPayload(sessionId = "session", peerConnected = true)))
        observed(3, "a"); runCurrent()
        events.send(PhoneEvent("presentation.stop", PhoneEventPayload(sessionId = "session", instanceId = "run", seq = 4, deckId = "deck")))
        runCurrent()
        assertNull(controller.state.value.observedSlide)
        assertEquals("First slide", previews().nextLabel)
        controller.jump("deck", "b"); runCurrent(); assertEquals(3, jumps.size)
        controller.forgetLocally(); runCurrent()
        assertEquals(0, controller.slidePreviews.value.slides.size)
    }
}
