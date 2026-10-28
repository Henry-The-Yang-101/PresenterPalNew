package com.presenterpal.connection

import kotlinx.serialization.Serializable

// Normalised position inside the slide (0,0 top-left, 1,1 bottom-right). The phone
// repeats this while the laser is on; the desktop hides the dot when updates stop.
@Serializable
data class PointerUpdate(val x: Double, val y: Double, val color: String) {
    fun validate(): PointerUpdate {
        if (!x.isFinite() || !y.isFinite() || x !in 0.0..1.0 || y !in 0.0..1.0 ||
            !color.matches(Regex("#[0-9A-Fa-f]{6}"))) {
            throw ConnectionFailure(400, "invalid_message", "Invalid pointer update")
        }
        return this
    }
    fun event(sessionId: String) = EventPayload(sessionId = sessionId, x = x, y = y, color = color)
}
