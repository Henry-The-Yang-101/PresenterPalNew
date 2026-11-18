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

    @Test
    fun `pointer updates are normalised bounded and carry no routing`() {
        val valid = """{"v":1,"type":"pointer.update","payload":{"x":0.5,"y":0.25,"color":"#EA4D47"}}"""
        assertEquals(ClientCommand.Pointer(PointerUpdate(0.5, 0.25, "#EA4D47")), decodeClientCommand(valid))
        for (invalid in listOf(valid.replace("0.5", "1.5"), valid.replace("0.25", "-0.1"),
            valid.replace("#EA4D47", "red"), valid.replace("#EA4D47", "#EA4D4"),
            valid.replace("\"color\":\"#EA4D47\"", "\"color\":\"#EA4D47\",\"recipient\":\"other\""),
            """{"v":1,"type":"pointer.update"}""", """{"v":1,"type":"pointer.update","payload":{"x":0.5,"y":0.5}}""")) {
            assertFailsWith<ConnectionFailure> { decodeClientCommand(invalid) }
        }
    }

    @Test
    fun `pointer dot size is optional and bounded`() {
        val base = """{"v":1,"type":"pointer.update","payload":{"x":0.5,"y":0.25,"color":"#EA4D47"%s}}"""
        fun decode(extra: String) = decodeClientCommand(base.format(extra))
        assertEquals(ClientCommand.Pointer(PointerUpdate(0.5, 0.25, "#EA4D47", DefaultDotSize)), decode(""))
        for (size in listOf(MinDotSize, 30, MaxDotSize)) {
            assertEquals(ClientCommand.Pointer(PointerUpdate(0.5, 0.25, "#EA4D47", size)), decode(""","size":$size"""))
        }
        for (size in listOf("7", "65", "-1", "0", "22.5", "\"big\"", "null")) {
            assertFailsWith<ConnectionFailure>(size) { decode(""","size":$size""") }
        }
    }

    @Test
    fun `pen messages require a slide target and only updates carry position stroke and color`() {
        val target = """"instanceId":"run","slideId":"slide""""
        val update = """{"v":1,"type":"pen.update","payload":{$target,"x":0.5,"y":0.25,"strokeId":"stroke-1"}}"""
        assertEquals(ClientCommand.Pen(PenCommand.UPDATE, PenInput("run", "slide", 0.5, 0.25, "stroke-1")),
            decodeClientCommand(update))
        val colored = update.replace("\"stroke-1\"", "\"stroke-1\",\"color\":\"#4A4AFF\"")
        assertEquals(ClientCommand.Pen(PenCommand.UPDATE, PenInput("run", "slide", 0.5, 0.25, "stroke-1", "#4A4AFF")),
            decodeClientCommand(colored))
        assertEquals(ClientCommand.Pen(PenCommand.ERASE, PenInput("run", "slide")),
            decodeClientCommand("""{"v":1,"type":"pen.erase","payload":{$target}}"""))
        assertEquals(ClientCommand.Pen(PenCommand.UNDO, PenInput("run", "slide")),
            decodeClientCommand("""{"v":1,"type":"pen.undo","payload":{$target}}"""))
        for (invalid in listOf(update.replace("pen.update", "pen.stop"), update.replace("0.25", "1.25"),
            update.replace("stroke-1", "../stroke"), update.replace("\"slideId\":", "\"sessionId\":"),
            colored.replace("#4A4AFF", "blue"), colored.replace("#4A4AFF", "#4A4AFF80"),
            """{"v":1,"type":"pen.erase","payload":{$target,"color":"#4A4AFF"}}""",
            """{"v":1,"type":"pen.undo","payload":{$target,"color":"#4A4AFF"}}""",
            """{"v":1,"type":"pen.update","payload":{$target}}""")) {
            assertFailsWith<ConnectionFailure> { decodeClientCommand(invalid) }
        }
    }
}
