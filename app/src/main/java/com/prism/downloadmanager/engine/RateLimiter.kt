package com.prism.downloadmanager.engine

import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/**
 * Thread-safe token-bucket rate limiter matching prism-engine's hierarchical limiter.
 * A limit of 0 means unlimited. Live-adjustable while downloads run.
 */
class RateLimiter(initialBytesPerSec: Long = 0L) {
    private val limit = AtomicLong(initialBytesPerSec.coerceAtLeast(0L))
    private val lock = Any()
    private var tokens: Double = 0.0
    private var lastRefillNs: Long = System.nanoTime()

    fun setLimit(bytesPerSec: Long) {
        synchronized(lock) {
            limit.set(bytesPerSec.coerceAtLeast(0L))
            tokens = bytesPerSec.toDouble()
            lastRefillNs = System.nanoTime()
        }
    }

    fun getLimit(): Long = limit.get()

    /**
     * Blocks until [requestedBytes] (capped to 16 KiB slices) can be consumed.
     */
    fun acquire(requestedBytes: Int, isCancelled: () -> Boolean): Int {
        val rate = limit.get()
        if (rate <= 0L || requestedBytes <= 0) return requestedBytes

        val slice = min(requestedBytes, 16 * 1024)
        while (!isCancelled()) {
            val sleepMs: Long
            synchronized(lock) {
                val currentRate = limit.get()
                if (currentRate <= 0L) return requestedBytes

                val now = System.nanoTime()
                val elapsedSec = ((now - lastRefillNs).coerceAtLeast(0L)) / 1_000_000_000.0
                lastRefillNs = now

                val maxBurst = (currentRate * 0.5).coerceAtLeast(32 * 1024.0)
                tokens = min(maxBurst, tokens + elapsedSec * currentRate)

                if (tokens >= slice) {
                    tokens -= slice
                    return slice
                }

                val deficit = slice - tokens
                sleepMs = ((deficit / currentRate) * 1000.0).toLong().coerceIn(5L, 250L)
            }
            try {
                Thread.sleep(sleepMs)
            } catch (_: InterruptedException) {
                return 0
            }
        }
        return 0
    }
}
