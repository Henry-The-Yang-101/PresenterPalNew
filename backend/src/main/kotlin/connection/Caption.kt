package com.presenterpal.connection

import kotlinx.serialization.Serializable

@Serializable
data class CaptionUpdate(val instanceId: String, val text: String) {
    fun validate(): CaptionUpdate {
        if (!validPresentationId(instanceId) ||
            text.length > 240 || text.any { it.isISOControl() }) {
            throw ConnectionFailure(400, "invalid_message", "Invalid caption update")
        }
        return this
    }
}
