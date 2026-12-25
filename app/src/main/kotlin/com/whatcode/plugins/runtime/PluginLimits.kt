package com.whatcode.plugins.runtime

/**
 * How much a plugin may use. Going over any of these stops the plugin; it never slows the app down or crashes it.
 *
 *  - [timeMs]: how long one entry of the plugin may run (starting it, one message, one timer) before it is stopped.
 *  - [memoryMb]: everything the plugin's own world may hold at once.
 *  - [callsPerSecond]: how many times it may call the `whatcode` API in one second.
 */
data class PluginLimits(val timeMs: Int, val memoryMb: Int, val callsPerSecond: Int, val stackBytes: Long = STACK_BYTES) {

    val memoryBytes: Long get() = memoryMb * 1024L * 1024L

    companion object {
        val TIME_RANGE = 50..60_000
        val MEMORY_RANGE = 4..256
        val CALLS_RANGE = 1..2_000

        /** The presets of the drop-down on the plugin's page. The default is among them. */
        val TIME_PRESETS = listOf(500, 2_000, 10_000)
        val MEMORY_PRESETS = listOf(16, 32, 64, 128)
        val CALLS_PRESETS = listOf(20, 100, 500)

        val DEFAULT = PluginLimits(timeMs = 2_000, memoryMb = 32, callsPerSecond = 100)

        /** The deepest the script's own stack may go, in bytes; the threads that run plugins have room for more. */
        const val STACK_BYTES = 512 * 1024L
    }
}

/**
 * What the person changed. A limit that was never changed is null and follows [PluginLimits.DEFAULT], so a later
 * version of the app can move a default and plugins that were never touched move with it.
 */
data class LimitChoices(val timeMs: Int? = null, val memoryMb: Int? = null, val callsPerSecond: Int? = null) {

    val isDefault: Boolean get() = timeMs == null && memoryMb == null && callsPerSecond == null

    /** The limits in force. A saved number outside its range (an edited file) falls back to the default. */
    fun resolve(caps: PluginCaps = PluginCaps()): PluginLimits {
        val d = PluginLimits.DEFAULT
        return PluginLimits(
            timeMs = timeMs?.takeIf { it in PluginLimits.TIME_RANGE.first..caps.timeMs } ?: d.timeMs,
            memoryMb = memoryMb?.takeIf { it in PluginLimits.MEMORY_RANGE.first..caps.memoryMb } ?: d.memoryMb,
            callsPerSecond = callsPerSecond?.takeIf { it in PluginLimits.CALLS_RANGE.first..caps.callsPerSecond } ?: d.callsPerSecond,
            stackBytes = caps.stackKb * 1024L,
        )
    }
}

/** The highest limits a plugin's page offers, and the script stack; changed on Settings > Tools > Plugins. */
data class PluginCaps(
    val timeMs: Int = PluginLimits.TIME_RANGE.last,
    val memoryMb: Int = PluginLimits.MEMORY_RANGE.last,
    val callsPerSecond: Int = PluginLimits.CALLS_RANGE.last,
    val stackKb: Int = (PluginLimits.STACK_BYTES / 1024).toInt(),
)
