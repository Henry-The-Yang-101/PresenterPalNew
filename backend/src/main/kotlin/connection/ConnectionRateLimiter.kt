package com.presenterpal.connection

// Fixed one-minute windows, bounded storage, and no untrusted forwarded-IP headers.
class ConnectionRateLimiter(private val now: () -> Long = System::currentTimeMillis) {
    private data class Window(val expiresAt: Long, var count: Int)
    private val windows = mutableMapOf<String, Window>()

    @Synchronized
    fun allow(key: String, maximum: Int): Boolean {
        val timestamp = now()
        var window = windows[key]
        if (window == null || timestamp >= window.expiresAt) {
            sweep()
            if (windows.size >= 10_000) return false
            window = Window(timestamp + 60_000, 0)
            windows[key] = window
        }
        if (window.count >= maximum) return false
        window.count++
        return true
    }

    @Synchronized
    fun sweep() {
        val timestamp = now()
        windows.entries.removeIf { timestamp >= it.value.expiresAt }
    }
}
