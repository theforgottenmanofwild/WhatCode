package com.whatcode.diagnostics

import java.io.File

/** The last result of the Environment check, kept in a file so that diagnostics can include it without running it again. */
class LastEnvCheck(private val file: File) {

    fun save(report: String, at: Long) {
        file.parentFile?.mkdirs()
        file.writeText("$at\n$report")
    }

    /** The time it was made (milliseconds) and the text, or null when there is none. */
    fun read(): Pair<Long, String>? {
        val text = runCatching { file.readText() }.getOrNull() ?: return null
        val at = text.substringBefore('\n').toLongOrNull() ?: return null
        return at to text.substringAfter('\n', "")
    }
}

/**
 * The one text file "Share diagnostics" sends: what the phone and the app are, the last Environment check and the error
 * log, with every secret taken out by [DiagnosticsRedactor]. No Android here (unit tested).
 */
object DiagnosticsReport {
    const val ERROR_LOG_LIMIT = 48 * 1024

    fun build(
        madeAt: String,
        facts: List<Pair<String, String>>,
        environmentCheck: String?,
        environmentCheckAt: String?,
        errorLog: String?,
    ): String {
        val raw = buildString {
            appendLine("WhatCode diagnostics")
            appendLine("Made $madeAt")
            appendLine("Passwords, tokens, keys and the names in folder paths are taken out. Read it before you send it.")
            appendLine()
            appendLine("== Phone and app ==")
            for ((k, v) in facts) appendLine("$k: $v")
            appendLine()
            appendLine("== Environment check ==")
            if (environmentCheck.isNullOrBlank()) {
                appendLine("Not run yet (Settings > Tools > Terminal > Environment check).")
            } else {
                if (environmentCheckAt != null) appendLine("Run $environmentCheckAt")
                appendLine(environmentCheck.trimEnd())
            }
            appendLine()
            appendLine("== Error log ==")
            val log = errorLog?.trim().orEmpty()
            // Cleaned before it is cut, so that the cut cannot take the first line of a key and leave the rest.
            if (log.isEmpty()) appendLine("Nothing was written down.") else appendLine(lastPart(DiagnosticsRedactor.clean(log)))
        }
        return DiagnosticsRedactor.clean(raw)
    }

    /** The end of [log] when it is long, starting at a line, with a note that the beginning is not here. */
    fun lastPart(log: String): String {
        if (log.length <= ERROR_LOG_LIMIT) return log
        val tail = log.takeLast(ERROR_LOG_LIMIT)
        val cut = tail.indexOf('\n')
        return "(earlier entries left out)\n" + if (cut >= 0) tail.substring(cut + 1) else tail
    }
}
