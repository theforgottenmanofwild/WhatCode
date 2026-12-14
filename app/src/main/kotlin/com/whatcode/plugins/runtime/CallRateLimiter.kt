package com.whatcode.plugins.runtime

/**
 * Counts a plugin's calls of the `whatcode` API over the last second. [record] says whether the calls fit in the limit;
 * one that does not stops the plugin. No Android here (unit tested).
 */
class CallRateLimiter(private val limit: Int, private val now: () -> Long = System::currentTimeMillis) {

    private val times = ArrayDeque<Long>()
    private val counts = ArrayDeque<Int>()
    private var total = 0

    /** Adds [n] calls made now. Returns false when the last second holds more than the limit. */
    @Synchronized
    fun record(n: Int = 1): Boolean {
        val t = now()
        while (times.isNotEmpty() && t - times.first() >= WINDOW_MS) {
            times.removeFirst()
            total -= counts.removeFirst()
        }
        times.addLast(t)
        counts.addLast(n)
        total += n
        return total <= limit
    }

    /** Calls counted in the last second, as of the last [record]. */
    @Synchronized
    fun inWindow(): Int = total

    private companion object {
        const val WINDOW_MS = 1000L
    }
}
