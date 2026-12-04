package com.presenterpal.app.ui

import kotlin.test.*

class PresenterFeedbackTest {
    @Test fun onlyMatchingVisibleToastsRepeat() {
        val feedback = PresenterFeedback()
        fun show(kind: ToastKind = ToastKind.Next) {
            feedback.show("Next slide", kind)
        }
        show()
        assertFalse(feedback.toast!!.repeated)
        show()
        assertTrue(feedback.toast!!.repeated)
        show(ToastKind.Info)
        assertFalse(feedback.toast!!.repeated)
        feedback.clear()
        show(ToastKind.Info)
        assertFalse(feedback.toast!!.repeated)
    }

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
