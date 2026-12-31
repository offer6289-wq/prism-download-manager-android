package com.prism.downloadmanager.engine

import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Remembers per-host connection limits when servers return 429 / 503 / 403
 * after a successful probe, matching prism-engine's HostLimits table.
 */
object HostLimits {
    private val limits = ConcurrentHashMap<String, Int>()

    private fun hostOf(url: String): String? = runCatching {
        URI(url).host?.lowercase()
    }.getOrNull()

    fun effectiveLimit(url: String, requested: Int): Int {
        val host = hostOf(url) ?: return requested
        val known = limits[host] ?: return requested
        return requested.coerceAtMost(known.coerceAtLeast(1))
    }

    fun recordLimit(url: String, activeConnections: Int) {
        val host = hostOf(url) ?: return
        val capped = activeConnections.coerceAtLeast(1)
        limits.compute(host) { _, existing ->
            if (existing == null) capped else minOf(existing, capped)
        }
    }

    fun clear() {
        limits.clear()
    }
}
