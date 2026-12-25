package com.whatcode.lsp

import com.whatcode.settings.TweakSettings
import com.whatcode.settings.Tweaks

/** The waits and limits of the language server client that can be changed on Settings > Tools > Language servers. */
data class LspTuning(
    val maxChars: Int = 3_000_000,
    val sendMs: Long = 400,
    val signatureMs: Long = 60,
    val usesMs: Long = 350,
    val formatMs: Long = 4_000,
    val connectMs: Int = 5_000,
    val tickMs: Long = 5_000,
    val cards: Int = 4,
    val listed: Int = 300,
    val restarts: Int = 3,
    val crashWindowMs: Long = 60_000,
) {
    companion object {
        /** What the client uses now; the editor screen sets it from the saved settings. */
        @Volatile
        var current = LspTuning()

        fun read(saved: TweakSettings) = LspTuning(
            maxChars = saved[Tweaks.LSP_MAX_CHARS],
            sendMs = saved[Tweaks.LSP_SEND].toLong(),
            signatureMs = saved[Tweaks.LSP_SIGNATURE].toLong(),
            usesMs = saved[Tweaks.LSP_USES].toLong(),
            formatMs = saved[Tweaks.LSP_FORMAT].toLong(),
            connectMs = saved[Tweaks.LSP_CONNECT],
            tickMs = saved[Tweaks.LSP_TICK].toLong(),
            cards = saved[Tweaks.LSP_CARDS],
            listed = saved[Tweaks.LSP_LISTED],
            restarts = saved[Tweaks.LSP_RESTARTS],
            crashWindowMs = saved[Tweaks.LSP_CRASH_WINDOW] * 1000L,
        )
    }
}
