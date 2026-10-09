package com.presenterpal

import com.presenterpal.connection.*
import kotlin.test.*

class ClientProtocolTest {
    @Test
    fun `allowlist accepts authentication heartbeat and two payload-free slide commands`() {
        assertEquals(ClientCommand.Authenticate("secret"),
            decodeClientCommand("""{"v":1,"type":"authenticate","payload":{"token":"secret"}}"""))
        assertEquals(ClientCommand.Heartbeat, decodeClientCommand("""{"v":1,"type":"heartbeat"}"""))
        assertEquals(ClientCommand.Navigate(SlideCommand.NEXT), decodeClientCommand("""{"v":1,"type":"slides.next"}"""))
        assertEquals(ClientCommand.Navigate(SlideCommand.PREV), decodeClientCommand("""{"v":1,"type":"slides.prev"}"""))
    }

    @Test
    fun `allowlist rejects unknown types versions payloads and client routing fields`() {
        val invalid = listOf(
            "{broken", """{"v":2,"type":"slides.next"}""", """{"type":"slides.next"}""",
            """{"v":1,"type":"slide.next"}""", """{"v":1,"type":"slides.jump"}""",
            """{"v":1,"type":"slides.next","payload":{}}""",
            """{"v":1,"type":"slides.next","payload":{"token":"secret"}}""",
            """{"v":1,"type":"heartbeat","payload":{"token":"secret"}}""",
            """{"v":1,"type":"slides.prev","sessionId":"another-session"}""",
            """{"v":1,"type":"slides.next","role":"desktop"}""",
            """{"v":1,"type":"slides.next","recipient":"other-desktop"}""",
            """{"v":1,"type":"authenticate","payload":{"token":"secret","recipient":"other"}}""",
        )
        invalid.forEach { text -> assertFailsWith<ConnectionFailure>(text) { decodeClientCommand(text) } }
    }
}
