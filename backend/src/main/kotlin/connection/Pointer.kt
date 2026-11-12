package com.presenterpal.connection

import kotlinx.serialization.Serializable

// Normalised position inside the slide (0,0 top-left, 1,1 bottom-right). The phone
// repeats this while the laser is on; the desktop hides the dot when updates stop.
const val MinDotSize = 8
const val MaxDotSize = 64
const val DefaultDotSize = 22

// [size] is the dot's diameter in CSS pixels; phones that predate the size control omit it.
@Serializable
data class PointerUpdate(val x: Double, val y: Double, val color: String, val size: Int = DefaultDotSize) {
    fun validate(): PointerUpdate {
        if (!x.isFinite() || !y.isFinite() || x !in 0.0..1.0 || y !in 0.0..1.0 ||
            !color.matches(Regex("#[0-9A-Fa-f]{6}")) || size !in MinDotSize..MaxDotSize) {
            throw ConnectionFailure(400, "invalid_message", "Invalid pointer update")
        }
        return this
    }
    fun event(sessionId: String) = EventPayload(sessionId = sessionId, x = x, y = y, color = color, size = size)
}
