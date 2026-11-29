package com.whatcode.git

import com.whatcode.settings.SettingsBackup
import java.net.URLEncoder

/**
 * Why a git request failed. [code] is one of the server's (`nogit`, `nopkg`, `nocwd`, `denied`, `bad`, `failed`) or one
 * the app adds: `offline` (the server cannot be reached), `old` (the server is older than the app and has no git
 * view), `protocol` (the answer was not understood) and `cancelled`.
 */
class GitFailure(val code: String, val message: String) {

    /** The failure in plain words, for the screen. */
    fun words(): String = when (code) {
        "nogit" -> "Git is not installed in Termux."
        "nopkg" -> "Termux's package manager was not found, so git cannot be installed from here."
        "nocwd" -> "This folder is not there, or Termux cannot see it."
        "denied" -> "Termux is not allowed to open this folder."
        "offline" -> "WhatCode cannot reach the server in Termux."
        "old" -> "The server in Termux is older than this app and cannot run git yet."
        "protocol" -> "The server's answer was not understood."
        "cancelled" -> "Cancelled."
        else -> message.ifBlank { "The request failed." }
    }
}

/** What one run of git printed and how it ended. A non-zero [exit] is an answer, not a failure of the request. */
class GitOutput(val exit: Int, val out: String, val err: String, val truncated: Boolean = false, val timedOut: Boolean = false) {
    val ok: Boolean get() = exit == 0

    /** What to tell the person when git said no: its own words, else what it printed. */
    fun message(): String = err.trim().ifBlank { out.trim() }.ifBlank { if (timedOut) "Git took too long and was stopped." else "Git ended with code $exit." }
}

/** What a request to the git view came to. */
sealed class GitResult<out T> {
    class Ok<T>(val value: T) : GitResult<T>()
    class Failed(val failure: GitFailure) : GitResult<Nothing>()
}

/** Whether git is there, from a `probe` request. [canInstall] is true when Termux has `pkg`. */
class GitProbe(val installed: Boolean, val version: String, val canInstall: Boolean)

/** Which long operation a repository is in the middle of, from a `state` request. */
class GitOpState(
    val repo: Boolean,
    val merging: Boolean = false,
    val cherryPicking: Boolean = false,
    val reverting: Boolean = false,
    val rebasing: Boolean = false,
    val bisecting: Boolean = false,
) {
    val any: Boolean get() = merging || cherryPicking || reverting || rebasing || bisecting

    /** The operation in plain words, or null. */
    fun label(): String? = when {
        rebasing -> "Rebase in progress"
        merging -> "Merge in progress"
        cherryPicking -> "Cherry-pick in progress"
        reverting -> "Revert in progress"
        bisecting -> "Bisect in progress"
        else -> null
    }
}

/** Extra things a run may carry. [timeoutSec] 0 leaves the time to the server; [stream] sends git's progress as it comes. */
class GitRunOptions(
    val stdin: String = "",
    val timeoutSec: Int = 0,
    val maxBytes: Int = 0,
    val stream: Boolean = false,
    val user: String = "",
    val pass: String = "",
)

/** A message of the server: a piece of git's progress, or the answer to a request. */
sealed class GitMessage {
    class Log(val id: Long, val text: String) : GitMessage()
    class Reply(val id: Long, val ok: Boolean, val body: Map<*, *>, val failure: GitFailure?) : GitMessage()
}

/** The addresses and JSON messages of the git view. No Android here (unit tested). */
object GitProtocol {

    fun path(token: String): String = "/git?token=" + URLEncoder.encode(token, "UTF-8")

    fun run(id: Long, cwd: String, args: List<String>, o: GitRunOptions = GitRunOptions()): String {
        val m = LinkedHashMap<String, Any?>()
        m["id"] = id
        m["op"] = "run"
        m["cwd"] = cwd
        m["args"] = args
        if (o.stdin.isNotEmpty()) m["stdin"] = o.stdin
        if (o.timeoutSec > 0) m["timeout"] = o.timeoutSec
        if (o.maxBytes > 0) m["maxBytes"] = o.maxBytes
        if (o.stream) m["stream"] = true
        if (o.user.isNotEmpty()) m["user"] = o.user
        if (o.pass.isNotEmpty()) m["pass"] = o.pass
        return SettingsBackup.Json.write(m)
    }

    /** A request that is not a run: `probe`, `install` or `state` (which needs the folder in [cwd]). */
    fun op(id: Long, name: String, cwd: String = "", ssh: Boolean = false): String {
        val m = LinkedHashMap<String, Any?>()
        m["id"] = id
        m["op"] = name
        if (cwd.isNotEmpty()) m["cwd"] = cwd
        if (ssh) m["ssh"] = true
        return SettingsBackup.Json.write(m)
    }

    /** The message in [text], or null if it is not one (a pong, or something else). */
    fun parse(text: String): GitMessage? {
        val m = runCatching { SettingsBackup.Json.parse(text) }.getOrNull() as? Map<*, *> ?: return null
        val id = (m["id"] as? Number)?.toLong() ?: return null
        if (m["type"] == "log") return GitMessage.Log(id, m["text"] as? String ?: "")
        if (m["ok"] == true) return GitMessage.Reply(id, true, m, null)
        return GitMessage.Reply(id, false, m, GitFailure(m["code"] as? String ?: "failed", m["error"] as? String ?: ""))
    }

    private fun number(m: Map<*, *>, key: String): Long = (m[key] as? Number)?.toLong() ?: 0L

    fun output(r: GitMessage.Reply): GitOutput? {
        if (!r.body.containsKey("exit")) return null
        return GitOutput(
            number(r.body, "exit").toInt(), r.body["out"] as? String ?: "", r.body["err"] as? String ?: "",
            r.body["truncated"] == true, r.body["timedOut"] == true,
        )
    }

    fun probe(r: GitMessage.Reply): GitProbe? {
        val installed = r.body["installed"] as? Boolean ?: return null
        return GitProbe(installed, r.body["version"] as? String ?: "", r.body["pkg"] == true)
    }

    fun state(r: GitMessage.Reply): GitOpState? {
        val repo = r.body["repo"] as? Boolean ?: return null
        fun flag(key: String) = r.body[key] == true
        return GitOpState(repo, flag("merging"), flag("cherryPicking"), flag("reverting"), flag("rebasing"), flag("bisecting"))
    }
}
