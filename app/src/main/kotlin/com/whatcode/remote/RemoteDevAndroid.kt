package com.whatcode.remote

import android.content.Context
import com.whatcode.lsp.LspCatalog
import com.whatcode.lsp.LspConnection
import com.whatcode.lsp.LspException
import com.whatcode.lsp.LspRoots
import com.whatcode.lsp.LspScheduler
import com.whatcode.lsp.LspServerSettings
import com.whatcode.lsp.ManagedServers
import com.whatcode.lsp.ServerDef
import com.whatcode.lsp.ServerSet
import com.whatcode.lsp.lspStore
import com.whatcode.settings.ValueStore
import java.util.concurrent.Executors

/** The choices about running language servers on a server over SSH, kept in the app's preferences. */
fun remoteDevSettings(context: Context): RemoteDevSettings {
    val prefs = context.applicationContext.getSharedPreferences(RemoteDevSettings.FILE, Context.MODE_PRIVATE)
    return RemoteDevSettings(object : ValueStore {
        override fun get(key: String): Any? = prefs.all[key]
        override fun put(key: String, value: Any?) {
            val e = prefs.edit()
            when (value) {
                null -> e.remove(key)
                is Boolean -> e.putBoolean(key, value)
                is Int -> e.putInt(key, value)
                else -> e.putString(key, value.toString())
            }
            e.apply()
        }
    })
}

private val io = Executors.newCachedThreadPool { r -> Thread(r, "remote-dev").apply { isDaemon = true } }

/**
 * The language servers that run on the server of the saved connection [connectionId], started over SSH in the folder of
 * each project and spoken to through the channel. Null when there is no such connection or it does not speak SSH.
 * [workspace] is the path of the folder open on that server.
 */
fun remoteServerSet(context: Context, connectionId: String, workspace: () -> String?, main: (Runnable) -> Unit): ServerSet? {
    val app = context.applicationContext
    val store = remoteStore(app)
    if (store.connection(connectionId)?.protocol?.usesSsh != true) return null
    val dev = remoteDevSettings(app)
    val lsp = lspStore(app)
    val listings = RemoteListings({ dir ->
        val connection = store.connection(connectionId) ?: return@RemoteListings null
        remoteLink(app).session(connection).run(retry = true) { c -> c.list(dir).map { it.name }.toSet() }
    })
    val servers = ManagedServers(
        defs = { LspCatalog.remote },
        settings = { LspServerSettings(lsp) },
        installed = { id -> dev.serverOn(connectionId, id) },
        roots = LspRoots({ dir -> listings.names(dir) }, workspace),
        connect = { key, def -> startOverSsh(app, connectionId, key, def, dev) },
        main = main,
    )
    return RemoteServerSet(servers, listings, workspace, { io.execute(it) }, main)
}

private const val LOOKUP_MS = 15_000L

/** Logs in to the server, checks that the program is there, starts it in the project folder and gives the connection to it. Blocks. */
private fun startOverSsh(
    context: Context,
    connectionId: String,
    key: LspScheduler.Key,
    def: ServerDef,
    dev: RemoteDevSettings,
): LspConnection {
    val connection = remoteStore(context).connection(connectionId) ?: throw LspException("This connection was deleted.")
    val link = remoteLink(context)
    val credentials = try {
        link.credentials(connection)
    } catch (e: RemoteException) {
        throw LspException("${e.failure.message} Open ${connection.name} in Remote files and log in first.")
    }
    val trusted = link.trusted(connection.id)
        ?: throw LspException("Open ${connection.name} in Remote files once, so that its server is trusted.")
    val session = try {
        SshConnector.open(connection, credentials, trusted)
    } catch (e: RemoteException) {
        throw LspException(e.failure.message)
    }
    try {
        val typed = dev.command(connectionId, def.id)
        val word = RemoteLaunch.programWord(def.launch, typed)
        if (word != null && SshExec.run(session, RemoteLaunch.lookupCommand(word), LOOKUP_MS).exit != 0) {
            throw LspException(RemoteLaunch.missing(word, connection.name))
        }
        val command = RemoteLaunch.execCommand(key.root, RemoteLaunch.program(def.launch, typed), replace = word != null)
        val running = SshExec.start(session, command)
        return LspConnection.overStreams(running.input, running.output, running)
    } catch (e: RemoteException) {
        session.disconnect()
        throw LspException(e.failure.message)
    } catch (e: Exception) {
        session.disconnect()
        throw e
    }
}
