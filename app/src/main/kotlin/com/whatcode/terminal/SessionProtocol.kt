package com.whatcode.terminal

import com.whatcode.settings.SettingsBackup
import java.net.URLEncoder

/** What the server says in a text frame. */
sealed class ServerMessage {
    /** The first message: what is about to be replayed, from which [offset] of the output, which holds [total] bytes. */
    data class Hello(val created: Boolean, val replay: String, val offset: Long, val total: Long) : ServerMessage()
    data class Exit(val code: Int) : ServerMessage()
    data class Failed(val message: String) : ServerMessage()
    object Pong : ServerMessage()
}

/** The addresses and small JSON messages the app and the server exchange. */
object SessionProtocol {

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun path(token: String, session: String, cols: Int, rows: Int, cwd: String, shell: String, offset: Long?): String {
        val sb = StringBuilder("/ws?token=${enc(token)}&session=${enc(session)}&cols=$cols&rows=$rows")
        if (cwd.isNotEmpty()) sb.append("&cwd=").append(enc(cwd))
        if (shell.isNotEmpty()) sb.append("&shell=").append(enc(shell))
        if (offset != null) sb.append("&offset=").append(offset)
        return sb.toString()
    }

    fun resize(cols: Int, rows: Int) = """{"type":"resize","cols":$cols,"rows":$rows}"""
    const val PING = """{"type":"ping"}"""
    const val CLOSE = """{"type":"close"}"""
    fun keep(seconds: Int) = """{"keepSeconds":$seconds}"""

    /** The message in [text], or null if it is not one the app knows. */
    fun parse(text: String): ServerMessage? {
        val m = runCatching { SettingsBackup.Json.parse(text) }.getOrNull() as? Map<*, *> ?: return null
        fun number(key: String) = (m[key] as? Long) ?: 0L
        return when (m["type"]) {
            "hello" -> ServerMessage.Hello(m["created"] == true, m["replay"] as? String ?: "full", number("offset"), number("total"))
            "exit" -> ServerMessage.Exit(number("code").toInt())
            "error" -> ServerMessage.Failed(m["message"] as? String ?: "The server could not start the shell")
            "pong" -> ServerMessage.Pong
            else -> null
        }
    }

    /** What a /status answer reports: the server's version and how many shells it holds. */
    data class Status(val version: String, val sessions: Int)

    fun status(body: String): Status? {
        val m = runCatching { SettingsBackup.Json.parse(body.trim()) }.getOrNull() as? Map<*, *> ?: return null
        val version = m["version"] as? String ?: return null
        return Status(version, (m["sessions"] as? Long)?.toInt() ?: 0)
    }
}

/** How long to wait before the next try to reconnect: half a second, doubling up to 15 seconds. */
class Backoff(private val first: Long = 500, private val longest: Long = 15_000) {
    private var next = first
    fun delay(): Long = next.also { next = minOf(next * 2, longest) }
    fun reset() {
        next = first
    }
}
