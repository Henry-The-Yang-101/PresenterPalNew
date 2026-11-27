package com.presenterpal.app.captions

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CaptionTranscriptTest {
    @Test
    fun draftsReplaceOnlyTheCurrentPhrase() {
        val captions = CaptionTranscript()
        assertEquals("Welcome.", captions.update("Welcome.", isFinal = true))
        assertEquals("Welcome. Here's the", captions.update("Here's the", isFinal = false))
        assertEquals("Welcome. Here are our results", captions.update("Here are our results", isFinal = false))
        assertEquals("Welcome. Here are our results.", captions.update("Here are our results.", isFinal = true))
        assertEquals("Welcome. Here are our results. Next slide.", captions.update("Next slide.", isFinal = true))
    }

    @Test
    fun revokedDraftAndNewWindowDiscardStaleText() {
        val captions = CaptionTranscript()
        captions.update("One\ncomplete\tphrase.", isFinal = true)
        captions.update("Wrong draft", isFinal = false)
        assertEquals("One complete phrase.", captions.update("", isFinal = false))
        captions.clear()
        assertEquals("New thought.", captions.update("New thought.", isFinal = false))
    }

    @Test
    fun longTranscriptKeepsRecentWholeWordsWithinTheWireLimit() {
        val captions = CaptionTranscript()
        val history = List(80) { index -> "word-$index" }.joinToString(" ")
        captions.update(history, isFinal = true)
        val tail = captions.update("Latest phrase.", isFinal = false)
        assertTrue(tail.length <= 240)
        assertTrue(tail.startsWith("word-"))
        assertTrue(tail.endsWith("word-79 Latest phrase."))
    }
}
