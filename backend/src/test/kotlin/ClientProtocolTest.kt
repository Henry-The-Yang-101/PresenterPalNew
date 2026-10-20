package com.presenterpal

import com.presenterpal.connection.*
import kotlin.test.*

class ClientProtocolTest {
    @Test
    fun `presentation fields are bounded and cannot carry routing or credentials`() {
        val valid = """{"v":1,"type":"presentation.state","payload":{"instanceId":"run","seq":1,"mode":"presenting","deckId":"deck","slideId":"slide","slideNumber":2,"slideCount":5}}"""
        assertIs<ClientCommand.Present>(decodeClientCommand(valid))
        for (invalid in listOf(valid.replace("\"seq\":1", "\"seq\":0"),
            valid.replace("\"slideNumber\":2", "\"slideNumber\":6"),
            valid.replace("presenting", "idle"), valid.replace("\"deckId\":", "\"token\":\"secret\",\"deckId\":"))) {
            assertFailsWith<ConnectionFailure> { decodeClientCommand(invalid) }
        }
    }

    @Test
    fun `allowlist accepts authentication heartbeat and two payload-free slide commands`() {
        assertEquals(ClientCommand.Authenticate("secret"),
            decodeClientCommand("""{"v":1,"type":"authenticate","payload":{"token":"secret"}}"""))
        assertEquals(ClientCommand.Heartbeat, decodeClientCommand("""{"v":1,"type":"heartbeat"}"""))
        assertEquals(ClientCommand.Navigate(SlideCommand.NEXT), decodeClientCommand("""{"v":1,"type":"slide.next"}"""))
        assertEquals(ClientCommand.Navigate(SlideCommand.PREV), decodeClientCommand("""{"v":1,"type":"slide.previous"}"""))
        assertEquals(ClientCommand.Navigate(SlideCommand.NEXT), decodeClientCommand("""{"v":1,"type":"slides.next"}"""))
        assertEquals(ClientCommand.Navigate(SlideCommand.PREV), decodeClientCommand("""{"v":1,"type":"slides.prev"}"""))
    }

    @Test
    fun `allowlist rejects unknown types versions payloads and client routing fields`() {
        val invalid = listOf(
            "{broken", """{"v":2,"type":"slide.next"}""", """{"type":"slide.next"}""",
            """{"v":1,"type":"slide.jump"}""", """{"v":1,"type":"slides.jump"}""",
            """{"v":1,"type":"slide.next","payload":{}}""",
            """{"v":1,"type":"slide.next","payload":{"token":"secret"}}""",
            """{"v":1,"type":"heartbeat","payload":{"token":"secret"}}""",
            """{"v":1,"type":"slide.previous","sessionId":"another-session"}""",
            """{"v":1,"type":"slide.next","role":"desktop"}""",
            """{"v":1,"type":"slide.next","recipient":"other-desktop"}""",
            """{"v":1,"type":"authenticate","payload":{"token":"secret","recipient":"other"}}""",
        )
        invalid.forEach { text -> assertFailsWith<ConnectionFailure>(text) { decodeClientCommand(text) } }
    }
}
