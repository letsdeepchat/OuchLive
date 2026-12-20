package com.example.domain

/**
 * Lets one action through per [windowMs]. Used for Join, Send, call and camera buttons so a
 * double or triple tap can't join twice, send a message twice, or race the camera.
 */
class TapThrottle(private val windowMs: Long, private val clock: () -> Long) {
    private var last = Long.MIN_VALUE

    /** True if the action may run now (and starts a new window). */
    fun tryAcquire(): Boolean {
        val now = clock()
        if (last != Long.MIN_VALUE && now - last < windowMs) return false
        last = now
        return true
    }
}

/** Reconnect waits: exponential, capped, with full jitter so many phones don't reconnect in lockstep. */
object Backoff {
    fun delayMs(attempt: Int, baseMs: Long = 1_000, capMs: Long = 15_000, random: (Long) -> Long): Long {
        val ceiling = (baseMs shl attempt.coerceIn(0, 10)).coerceAtMost(capMs)
        // At least half the ceiling, so a reconnect never fires immediately in a tight loop.
        return ceiling / 2 + random(ceiling / 2 + 1)
    }
}
