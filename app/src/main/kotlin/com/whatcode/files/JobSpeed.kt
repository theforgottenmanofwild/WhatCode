package com.whatcode.files

import java.util.Locale

/**
 * The "how long, and how fast" tail of a finished job's message, such as " in 18 s · 109 files/s". Pure text, no
 * Android (unit tested). Meant to be added to the end of a sentence, so it starts with a space.
 */
object JobSpeed {

    /** Below this a rate is mostly noise, and so it is left out. */
    private const val MIN_RATE_MS = 1000L

    /** A rate below this reads as 0.0, which says nothing, so it is left out. */
    private const val MIN_RATE = 0.1

    /** 0.4 s, 2.5 s, 18 s, 1 min 05 s, 1 h 02 min. */
    fun duration(ms: Long): String {
        val total = maxOf(0L, ms)
        return when {
            total < 10_000 -> String.format(Locale.ROOT, "%.1f s", total / 1000.0)
            total < 60_000 -> "${total / 1000} s"
            total < 3_600_000 -> String.format(Locale.ROOT, "%d min %02d s", total / 60_000, (total / 1000) % 60)
            else -> String.format(Locale.ROOT, "%d h %02d min", total / 3_600_000, (total / 60_000) % 60)
        }
    }

    /**
     * " in 18 s · 109 files/s". The rate is left out for a single file, for a run under a second, and for one so slow
     * that it would read 0.0. Nothing at all when the time is not known ([elapsedMs] of 0 or less).
     */
    fun suffix(files: Int, elapsedMs: Long): String {
        if (elapsedMs <= 0) return ""
        val time = " in ${duration(elapsedMs)}"
        if (files < 2 || elapsedMs < MIN_RATE_MS) return time
        val rate = files * 1000.0 / elapsedMs
        if (rate < MIN_RATE) return time
        val text = if (rate < 10) String.format(Locale.ROOT, "%.1f", rate) else Math.round(rate).toString()
        return "$time · $text files/s"
    }
}
