package com.presenterpal.app.ui

import kotlin.test.*

class PresenterFeedbackTest {
    @Test fun rapidMessagesReplaceAndAnOldTimeoutCannotDismissTheReplacement() {
        val cues = mutableListOf<HapticCue>()
        val feedback = PresenterFeedback(cues::add)
        feedback.show("Next slide", ToastKind.Next)
        val first = feedback.toast!!.id
        repeat(20) { feedback.show("Previous slide", ToastKind.Previous) }
        feedback.dismiss(first)
        assertTrue(feedback.toastVisible)
        assertEquals("Previous slide", feedback.toast!!.text)
        assertEquals(List(21) { HapticCue.Light }, cues)
        feedback.dismiss(feedback.toast!!.id)
        assertFalse(feedback.toastVisible)
    }
}
