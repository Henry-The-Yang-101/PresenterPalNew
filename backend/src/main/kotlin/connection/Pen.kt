package com.presenterpal.connection

import kotlinx.serialization.Serializable

private val penColorPattern = Regex("#[0-9A-Fa-f]{6}")

enum class PenCommand(val wireType: String) {
    UPDATE("pen.update"),
    STOP("pen.stop"),
    ERASE("pen.erase"),
    UNDO("pen.undo"),
}

@Serializable
data class PenInput(
    val instanceId: String,
    val slideId: String,
    val x: Double? = null,
    val y: Double? = null,
    val strokeId: String? = null,
    val color: String? = null,
) {
    fun validate(command: PenCommand): PenInput {
        val validPosition = if (command == PenCommand.UPDATE) {
            x != null && x in 0.0..1.0 && y != null && y in 0.0..1.0 &&
                (strokeId == null || validPresentationId(strokeId)) &&
                (color == null || penColorPattern.matches(color))
        } else x == null && y == null && strokeId == null && color == null
        if (!validPresentationId(instanceId) || !validPresentationId(slideId) || !validPosition) {
            throw ConnectionFailure(400, "invalid_message", "Invalid pen input")
        }
        return this
    }

    fun event(sessionId: String) = EventPayload(sessionId = sessionId, instanceId = instanceId,
        slideId = slideId, x = x, y = y, strokeId = strokeId, color = color)
}
