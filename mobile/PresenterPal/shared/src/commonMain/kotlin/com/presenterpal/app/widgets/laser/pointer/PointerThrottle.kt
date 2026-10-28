package com.presenterpal.app.widgets.laser.pointer

import kotlin.math.abs

/**
 * Decides which positions are worth sending. A moved dot goes out at most every [minIntervalMillis];
 * a still one is repeated every [keepAliveMillis] because the desktop hides the dot after
 * half a second of silence.
 */
class PointerThrottle(
    private val minIntervalMillis: Long = 30,
    private val keepAliveMillis: Long = 200,
    private val epsilon: Float = 0.002f,
) {
    private var last: PointerPosition? = null
    private var lastSentAt = 0L

    fun shouldSend(position: PointerPosition, nowMillis: Long): Boolean {
        val previous = last
        val elapsed = nowMillis - lastSentAt
        val send = previous == null || elapsed >= keepAliveMillis ||
            (elapsed >= minIntervalMillis && (abs(position.x - previous.x) > epsilon || abs(position.y - previous.y) > epsilon))
        if (send) {
            last = position
            lastSentAt = nowMillis
        }
        return send
    }

    /** Makes the next position go out immediately, for changes the position alone doesn't show (like the colour). */
    fun reset() {
        last = null
    }
}
