package com.presenterpal

import com.presenterpal.connection.*
import kotlin.test.*

class SlideTargetTest {
    @Test fun `jump requires bounded IDs and rejects routing and numeric overrides`() {
        val valid = """{"v":1,"type":"slide.goto","payload":{"deckId":"deck","slideId":"b"}}"""
        assertEquals(ClientCommand.Navigate(SlideCommand.GOTO, SlideTarget("deck", "b")), decodeClientCommand(valid))
        for (text in listOf(valid.replace("\"b\"", "\"../b\""),
            valid.replace("\"b\"", "\"b\",\"slideNumber\":2"),
            valid.replace("\"b\"", "\"b\",\"sessionId\":\"other\""),
            """{"v":1,"type":"slide.goto"}""")) assertFailsWith<ConnectionFailure> { decodeClientCommand(text) }
    }
    @Test fun `jump checks authorization membership and current ordering without queueing`() {
        val store = InMemorySessionStore(testConnectionConfig().session)
        val session = store.create(); val desktop = store.connect(session.desktopToken)
        val pair = store.requestPairing(PairingRequest(session.code, "Phone")); val phone = store.connect(pair.phoneToken)
        val target = SlideTarget("deck", "b")
        assertFailsWith<ConnectionFailure> { store.relaySlide(phone, SlideCommand.GOTO, target) }
        store.decide(session.desktopToken, session.sessionId, pair.requestId, true)
        assertFailsWith<ConnectionFailure> { store.relaySlide(desktop, SlideCommand.GOTO, target) }
        store.syncPreviews(desktop, ClientCommand.Manifest(manifestFixture(slides = listOf(PreviewEntry("a"), PreviewEntry("b")))))
        while (desktop.events.tryReceive().isSuccess) { }
        store.relaySlide(phone, SlideCommand.GOTO, target)
        val event = desktop.events.tryReceive().getOrThrow()
        assertEquals("slide.goto", event.type); assertEquals("b", event.payload.slideId); assertEquals(2, event.payload.slideNumber)
        store.syncPreviews(desktop, ClientCommand.Manifest(manifestFixture("reordered", listOf(PreviewEntry("b"), PreviewEntry("a")))))
        store.relaySlide(phone, SlideCommand.GOTO, target)
        assertEquals(1, desktop.events.tryReceive().getOrThrow().payload.slideNumber)
        for (stale in listOf(SlideTarget("other", "b"), SlideTarget("deck", "missing"))) {
            assertEquals("stale_slide", assertFailsWith<ConnectionFailure> { store.relaySlide(phone, SlideCommand.GOTO, stale) }.error)
        }
        store.disconnect(desktop)
        assertEquals("desktop_offline", assertFailsWith<ConnectionFailure> { store.relaySlide(phone, SlideCommand.GOTO, target) }.error)
        store.close()
    }
}
