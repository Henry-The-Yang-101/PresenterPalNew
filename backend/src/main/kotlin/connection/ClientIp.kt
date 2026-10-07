package com.presenterpal.connection

import java.net.InetAddress

// Caddy must overwrite X-Real-IP, and the application must bind to loopback.
// Never resolve a user-supplied hostname or trust a header from a remote peer.
internal fun rateLimitClientIp(peer: String, forwarded: String?, trustLoopbackProxy: Boolean): String {
    if (!trustLoopbackProxy || peer !in setOf("127.0.0.1", "::1", "0:0:0:0:0:0:0:1")) return peer
    val candidate = forwarded?.trim() ?: return peer
    val ipv4 = candidate.split('.').let { parts ->
        parts.size == 4 && parts.all { part ->
            part.isNotEmpty() && part.length <= 3 && part.all { it in '0'..'9' } &&
                part.toInt() in 0..255
        }
    }
    val ipv6 = ':' in candidate && candidate.length <= 45 && candidate.all { it in "0123456789abcdefABCDEF:." }
    if (!ipv4 && !ipv6) return peer
    return runCatching { InetAddress.getByName(candidate).hostAddress }.getOrNull() ?: peer
}
