package com.whatcode.remote

/**
 * The open connections of the app, one per saved connection, shared by the Remote files screen and the editor tabs
 * that save back. A password typed for a connection that asks each time is only kept here, in memory, until the
 * connection is forgotten. No Android here (unit tested).
 */
class RemoteLink(
    private val store: RemoteStore,
    private val make: (RemoteConnection, Credentials, String?) -> RemoteClient = RemoteClient.Companion::create,
) {
    private class Entry(val connection: RemoteConnection, var typed: String?, val session: RemoteSession)

    private val live = HashMap<String, Entry>()

    /** The session for [connection]; a new one when the saved connection was edited since. */
    @Synchronized
    fun session(connection: RemoteConnection): RemoteSession {
        live[connection.id]?.let { if (it.connection == connection) return it.session }
        live.remove(connection.id)?.session?.close()
        lateinit var entry: Entry
        val session = RemoteSession {
            make(connection, store.credentials(connection, entry.typed), store.trusted(connection.id))
        }
        entry = Entry(connection, null, session)
        live[connection.id] = entry
        return session
    }

    /** Remembers a password just typed, for this session only. */
    @Synchronized
    fun typePassword(connection: RemoteConnection, password: String) {
        session(connection)
        live[connection.id]?.typed = password
    }

    /** What is needed to log in to [connection] now, including a password typed in this run. */
    @Synchronized
    fun credentials(connection: RemoteConnection): Credentials = store.credentials(connection, live[connection.id]?.typed)

    /** The remembered identity of the server of [id], or null. */
    fun trusted(id: String): String? = store.trusted(id)

    /** Hangs up and forgets everything held for [id]. */
    @Synchronized
    fun forget(id: String) {
        live.remove(id)?.session?.close()
    }

    @Synchronized
    fun closeAll() {
        live.values.forEach { it.session.close() }
        live.clear()
    }

    @Synchronized
    fun isOpen(id: String): Boolean = live.containsKey(id)
}
