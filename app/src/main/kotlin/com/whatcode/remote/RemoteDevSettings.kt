package com.whatcode.remote

import com.whatcode.settings.ValueStore

/**
 * The choices for running language servers on a server over SSH: for each saved connection and each server of the
 * catalog, whether it is started on that server, and the command to start it with when the usual one does not fit
 * (a program in a folder that is not on the login path, a different flag). Everything is off until switched on, and
 * nothing here holds a password or a key. No Android here (unit tested).
 */
class RemoteDevSettings(private val store: ValueStore) {

    /** True when the server [serverId] is to be started on the server of [connectionId]. */
    fun serverOn(connectionId: String, serverId: String): Boolean =
        isName(connectionId, CONNECTION) && isName(serverId, SERVER) && store.get(key(connectionId, serverId, ON)) as? Boolean ?: false

    fun setServerOn(connectionId: String, serverId: String, on: Boolean) {
        if (isName(connectionId, CONNECTION) && isName(serverId, SERVER)) store.put(key(connectionId, serverId, ON), if (on) true else null)
    }

    /** The command typed for this server on this connection; "" when the usual one is used. */
    fun command(connectionId: String, serverId: String): String {
        if (!isName(connectionId, CONNECTION) || !isName(serverId, SERVER)) return ""
        return (store.get(key(connectionId, serverId, COMMAND)) as? String)?.takeIf { isCommand(it) } ?: ""
    }

    /** Saves [text] as the command; returns false, and saves nothing, when it is not one line of plain text. A blank text clears it. */
    fun setCommand(connectionId: String, serverId: String, text: String): Boolean {
        if (!isName(connectionId, CONNECTION) || !isName(serverId, SERVER)) return false
        val t = text.trim()
        if (t.isEmpty()) {
            store.put(key(connectionId, serverId, COMMAND), null)
            return true
        }
        if (!isCommand(t)) return false
        store.put(key(connectionId, serverId, COMMAND), t)
        return true
    }

    /** Switches off each of [serverIds] on the connection [connectionId] and forgets the commands typed for them. */
    fun reset(connectionId: String, serverIds: List<String>) {
        for (id in serverIds) {
            setServerOn(connectionId, id, false)
            setCommand(connectionId, id, "")
        }
    }

    companion object {
        const val FILE = "remote_dev"
        private const val PREFIX = "srv."
        private const val ON = "on"
        private const val COMMAND = "cmd"
        private const val MAX_COMMAND = 300
        private val CONNECTION = Regex("[A-Za-z0-9-]{1,64}")
        private val SERVER = Regex("[a-z0-9_.-]{1,40}")

        private fun isName(text: String, shape: Regex) = shape.matches(text)

        fun key(connectionId: String, serverId: String, what: String) = "$PREFIX$connectionId.$serverId.$what"

        /** A command that can be saved: one line, not empty, not longer than [MAX_COMMAND], with no control characters. */
        fun isCommand(text: String): Boolean = text.isNotBlank() && text.length <= MAX_COMMAND && text.none { it.isISOControl() }

        private fun parts(key: String, what: String): Boolean {
            if (!key.startsWith(PREFIX) || !key.endsWith(".$what")) return false
            val middle = key.removePrefix(PREFIX).removeSuffix(".$what")
            // A connection id has no dot, so the first dot ends it, and what is left is the server.
            val dot = middle.indexOf('.')
            if (dot < 1) return false
            return isName(middle.substring(0, dot), CONNECTION) && isName(middle.substring(dot + 1), SERVER)
        }

        /** True when [key] is a switch this class saves (for the settings backup). */
        fun isSwitchKey(key: String): Boolean = parts(key, ON)

        /** True when [key] is a command this class saves (for the settings backup). */
        fun isCommandKey(key: String): Boolean = parts(key, COMMAND)
    }
}
