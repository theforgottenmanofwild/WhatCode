package com.whatcode.lsp

import com.whatcode.terminal.JobApi

private const val CHUNK = 64 * 1024
private const val MAX_FAILURES = 5

/**
 * Follows a job of the terminal server until it ends: its log is handed to [output] as it grows, then [ended] is told
 * the exit code, or why it can no longer be followed. It blocks the calling thread. [what] names the job in that
 * message.
 */
internal fun followJob(
    client: JobApi,
    id: String,
    what: String,
    sleep: (Long) -> Unit,
    pollMs: Long,
    output: (String) -> Unit,
    ended: (code: Int?, failure: String?) -> Unit,
) {
    var offset = 0L
    var failures = 0
    while (true) {
        val chunk = runCatching { client.log(id, offset, CHUNK) }.getOrNull()
        if (!chunk.isNullOrEmpty()) {
            offset += chunk.toByteArray(Charsets.UTF_8).size
            output(chunk)
        }
        val rows = runCatching { client.list() }
        if (rows.isFailure) {
            if (++failures >= MAX_FAILURES) {
                ended(null, "Lost contact with the terminal server: " + (rows.exceptionOrNull()?.message ?: "no answer") + ".")
                return
            }
        } else {
            failures = 0
            val row = rows.getOrThrow().firstOrNull { it.id == id }
            if (row == null) {
                ended(null, "The terminal server no longer lists this $what, so it ended before it could finish.")
                return
            }
            if (row.status != "running") {
                // What was printed last is read before the end is told.
                val rest = runCatching { client.log(id, offset, CHUNK) }.getOrNull()
                if (!rest.isNullOrEmpty()) output(rest)
                ended(row.exitCode, null)
                return
            }
        }
        if (chunk.isNullOrEmpty()) sleep(pollMs)
    }
}
