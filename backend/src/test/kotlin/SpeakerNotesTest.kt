package com.presenterpal

import com.presenterpal.connection.*
import kotlin.test.*

class SpeakerNotesTest {
    private val notes = NotesUpdate("deck", listOf(SlideNotes("slide-1", "Open with the demo"), SlideNotes("slide-2")))

    @Test fun `notes messages are validated before dispatch`() {
        val command = decodeClientCommand("""{"v":1,"type":"notes.update","payload":{"deckId":"deck","notes":[{"slideId":"s1","text":"Hi"}]}}""")
        assertEquals(ClientCommand.Notes(NotesUpdate("deck", listOf(SlideNotes("s1", "Hi")))), command)
        for (invalid in listOf(
            notes.copy(notes = emptyList()),
            notes.copy(notes = notes.notes + notes.notes[0]),
            notes.copy(deckId = "bad deck"),
            notes.copy(notes = listOf(SlideNotes("slide-1", "x".repeat(MAX_NOTES_CHARACTERS + 1)))),
        )) assertFailsWith<ConnectionFailure> { invalid.validate() }
    }

    @Test fun `only the active desktop of an approved pair publishes notes and the phone receives replays`() {
        val store = InMemorySessionStore(testConnectionConfig().session)
        val session = store.create(); val desktop = store.connect(session.desktopToken)
        assertTrue(desktop.events.tryReceive().getOrThrow().payload.capabilities!!.contains("notes.v1"))
        val pair = store.requestPairing(PairingRequest(session.code, "Phone")); val phone = store.connect(pair.phoneToken)
        assertFailsWith<ConnectionFailure> { store.publishNotes(desktop, notes) }
        store.decide(session.desktopToken, session.sessionId, pair.requestId, true)
        assertFailsWith<ConnectionFailure> { store.publishNotes(phone, notes) }
        while (phone.events.tryReceive().isSuccess) { }

        store.publishNotes(desktop, notes)
        val relayed = phone.events.tryReceive().getOrThrow()
        assertEquals("notes.update", relayed.type)
        assertEquals(session.sessionId, relayed.payload.sessionId)
        assertEquals(notes.notes, relayed.payload.notes)

        store.disconnect(phone)
        val reconnected = store.connect(pair.phoneToken)
        val replay = generateSequence { reconnected.events.tryReceive().getOrNull() }.toList()
        assertEquals(notes.notes, replay.single { it.type == "notes.update" }.payload.notes)
        store.close()
    }
}
