package com.whatcode.lsp

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The connections to the language servers, shared by every open file: one connection for each address, opened when the
 * first file of a language that uses it is shown, and closed when the last of its files is closed. Files are told to
 * the server (opened, changed, saved, closed) in the order they happen, on one background thread; questions run on
 * other threads, after what was sent before them. Answers and diagnostics come back on the main thread, through [main].
 * No Android here (unit tested with a server on the computer).
 */
class LspManager(
    private val settings: () -> LspSettings,
    private val main: (Runnable) -> Unit,
) {
    enum class Phase { OFF, CONNECTING, READY, FAILED }

    /** Where one language stands: [message] is the reason when failed, and what the server offers when ready. */
    class State(val phase: Phase, val message: String?, val address: String?, val capabilities: LspClient.Capabilities?)

    interface Listener {
        fun diagnostics(uri: String, list: List<Diagnostic>)
        fun stateChanged()

        /** A server says what it answered for [kind] (`semanticTokens`, `inlayHint`, `codeLens`) is out of date. */
        fun refresh(kind: String) {}
    }

    @Volatile var listener: Listener? = null

    /** Makes the changes a server asks for (a fix that edits files while it runs); returns whether they were made. Called on a reading thread. */
    @Volatile var applyEdit: (Map<String, List<RangeEdit>>) -> Boolean = { false }

    private class Doc(val uri: String, val language: String, @Volatile var text: String) {
        var opened = false
    }

    private class Server(val address: LspSettings.Address) {
        var client: LspClient? = null
        var phase = Phase.CONNECTING
        var message: String? = null
        var connecting = false
        var lastAttempt = 0L
        val docs = LinkedHashMap<String, Doc>()
    }

    private val lock = Any()
    private val servers = HashMap<LspSettings.Address, Server>()
    private val sender = Executors.newSingleThreadExecutor { r -> Thread(r, "lsp-send").apply { isDaemon = true } }
    private val asker = Executors.newCachedThreadPool { r -> Thread(r, "lsp-ask").apply { isDaemon = true } }

    // ------------------------------------------------------------------ files

    /** A file is on screen: its server is connected to if it has to be, and the file is opened there. */
    fun fileShown(uri: String, language: String, text: String) {
        val address = settings().server(language)
        var stale: List<Pair<LspClient, String>> = emptyList()
        synchronized(lock) {
            stale = dropElsewhere(uri, address)
            if (address != null) {
                val s = servers.getOrPut(address) { Server(address) }
                val known = s.docs[uri]
                if (known != null) {
                    if (known.text != text) {
                        known.text = text
                        // A tab that was changed while it was away (a rename that reached it) tells the server now.
                        val c = s.client
                        if (known.opened && c != null) sender.execute { runCatching { c.change(uri, text) } }
                    }
                } else {
                    val doc = Doc(uri, language, text)
                    s.docs[uri] = doc
                    if (s.phase == Phase.READY && s.client?.alive == true) open(s, doc) else connect(s, force = false)
                }
            }
        }
        closeAll(stale)
        listener?.let { main(Runnable { it.stateChanged() }) }
    }

    /** Removes [uri] from every server but the one at [keep]; returns the closings to send. */
    private fun dropElsewhere(uri: String, keep: LspSettings.Address?): List<Pair<LspClient, String>> {
        val out = ArrayList<Pair<LspClient, String>>()
        val it = servers.values.iterator()
        while (it.hasNext()) {
            val s = it.next()
            if (s.address == keep) continue
            val d = s.docs.remove(uri) ?: continue
            s.client?.let { c -> if (d.opened) out.add(c to uri) }
            if (s.docs.isEmpty()) {
                s.client?.let { c -> out.add(c to "") }
                it.remove()
            }
        }
        return out
    }

    private fun closeAll(list: List<Pair<LspClient, String>>) {
        for ((client, uri) in list) {
            sender.execute { runCatching { if (uri.isEmpty()) client.close() else client.close(uri) } }
        }
    }

    /** The text of [uri] changed: the server is told, whole, the next time the sending thread is free. */
    fun changed(uri: String, text: String) {
        val send = synchronized(lock) {
            val d = servers.values.firstNotNullOfOrNull { it.docs[uri]?.let { doc -> it to doc } } ?: return
            d.second.text = text
            if (d.second.opened) d.first.client else null
        } ?: return
        sender.execute { runCatching { send.change(uri, text) } }
    }

    fun saved(uri: String, text: String) {
        val send = synchronized(lock) {
            val d = servers.values.firstNotNullOfOrNull { it.docs[uri]?.let { doc -> it to doc } } ?: return
            d.second.text = text
            if (d.second.opened) d.first.client else null
        } ?: return
        sender.execute { runCatching { send.save(uri, text) } }
    }

    fun fileClosed(uri: String) {
        val stale = synchronized(lock) { dropElsewhere(uri, null) }
        closeAll(stale)
    }

    /** Closes every file that is not in [uris] (the files that are open in the editor), and a server that is left with none. */
    fun retain(uris: Set<String>) {
        val stale = ArrayList<Pair<LspClient, String>>()
        synchronized(lock) {
            val gone = servers.values.flatMap { it.docs.keys }.filter { it !in uris }
            for (uri in gone) stale.addAll(dropElsewhere(uri, null))
        }
        closeAll(stale)
    }

    /** Ends every connection (the screen is going away). */
    fun shutdown() {
        val all = synchronized(lock) {
            val clients = servers.values.mapNotNull { it.client }
            servers.clear()
            clients
        }
        sender.execute { all.forEach { runCatching { it.close() } } }
        sender.shutdown()
        asker.shutdown()
    }

    /** Tries again to reach the server of [language] now, whatever happened before. */
    fun retry(language: String) {
        val address = settings().server(language) ?: return
        synchronized(lock) { servers[address]?.let { connect(it, force = true) } }
    }

    // ------------------------------------------------------------------ the connection

    /** Starts connecting [s] unless it is connected or already trying. Call with the lock held. */
    private fun connect(s: Server, force: Boolean) {
        if (s.connecting || s.client?.alive == true) return
        val now = System.currentTimeMillis()
        if (!force && s.phase == Phase.FAILED && now - s.lastAttempt < RETRY_MS) return
        s.connecting = true
        s.phase = Phase.CONNECTING
        s.message = null
        sender.execute { doConnect(s) }
    }

    private fun doConnect(s: Server) {
        var ready: LspClient? = null
        var failure: String? = null
        try {
            val connection = LspConnection.open(s.address.host, s.address.port)
            val client = LspClient(connection)
            client.onDiagnostics = { uri, list -> listener?.let { l -> main(Runnable { l.diagnostics(uri, list) }) } }
            client.onProgress = { listener?.let { l -> main(Runnable { l.stateChanged() }) } }
            client.onRefresh = { kind -> listener?.let { l -> main(Runnable { l.refresh(kind) }) } }
            client.onApplyEdit = { changes -> applyEdit(changes) }
            connection.onClosed = { why -> closed(s, client, why) }
            try {
                client.initialize()
            } catch (e: Exception) {
                connection.close()
                throw e
            }
            ready = client
        } catch (e: Exception) {
            failure = e.message ?: "Could not connect."
        }
        val toOpen = ArrayList<Doc>()
        val client = ready
        synchronized(lock) {
            s.connecting = false
            s.lastAttempt = System.currentTimeMillis()
            if (client != null && servers[s.address] === s) {
                s.client = client
                s.phase = Phase.READY
                s.message = describe(client.capabilities)
                for (d in s.docs.values) if (!d.opened) {
                    d.opened = true
                    toOpen.add(d)
                }
            } else if (client != null) {
                // Every file left while connecting.
                sender.execute { runCatching { client.close() } }
            } else {
                s.phase = Phase.FAILED
                s.message = failure
            }
        }
        if (client != null) for (d in toOpen) runCatching { client.open(d.uri, LspSettings.languageId(d.language), d.text) }
        listener?.let { l -> main(Runnable { l.stateChanged() }) }
    }

    private fun closed(s: Server, client: LspClient, why: String?) {
        synchronized(lock) {
            if (s.client !== client) return
            s.client = null
            s.phase = Phase.FAILED
            s.message = why ?: "The connection was closed."
            s.lastAttempt = System.currentTimeMillis()
            for (d in s.docs.values) d.opened = false
        }
        listener?.let { l -> main(Runnable { l.stateChanged() }) }
    }

    /** Opens [doc] on the server, in order with the other messages. Call with the lock held. */
    private fun open(s: Server, doc: Doc) {
        val client = s.client ?: return
        doc.opened = true
        sender.execute { runCatching { client.open(doc.uri, LspSettings.languageId(doc.language), doc.text) } }
    }

    fun describe(c: LspClient.Capabilities): String {
        val has = listOfNotNull(
            "suggestions".takeIf { c.completion },
            "information".takeIf { c.hover },
            "go to definition".takeIf { c.definition },
            "formatting".takeIf { c.formatting },
            "renaming".takeIf { c.rename },
            "quick fixes".takeIf { c.codeAction },
            "signatures".takeIf { c.signatureHelp },
            "references".takeIf { c.references },
            "inlay hints".takeIf { c.inlayHint },
            "code lens".takeIf { c.codeLens },
            "project symbols".takeIf { c.workspaceSymbol },
            "call hierarchy".takeIf { c.callHierarchy },
            "type hierarchy".takeIf { c.typeHierarchy },
            "smart selection".takeIf { c.selectionRange },
            "folding".takeIf { c.foldingRange },
            "links".takeIf { c.documentLink },
        )
        val name = c.serverName?.let { "$it: " } ?: ""
        return name + if (has.isEmpty()) "diagnostics only" else "diagnostics, " + has.joinToString(", ")
    }

    /** The state of the server of [language]: off when it is not switched on or has no address. */
    fun state(language: String): State {
        val address = settings().server(language) ?: return State(Phase.OFF, null, null, null)
        synchronized(lock) {
            val s = servers[address] ?: return State(Phase.CONNECTING, null, address.toString(), null)
            return State(s.phase, s.message, address.toString(), s.client?.capabilities)
        }
    }

    /** What the server of [language] is busy with (such as `Indexing 40%`), or null when it is idle or not connected. */
    fun busy(language: String): String? {
        val address = settings().server(language) ?: return null
        return synchronized(lock) { servers[address]?.client?.progressText() }
    }

    // ------------------------------------------------------------------ questions

    /**
     * Runs [work] on the server of [language] once everything sent so far has gone out, and calls [done] on the main
     * thread with the result, or with a sentence saying why there is none.
     */
    fun <T> ask(language: String, work: (LspClient) -> T, done: (T?, String?) -> Unit) {
        val address = settings().server(language)
        if (address == null) {
            main(Runnable { done(null, "The language server for $language is off.") })
            return
        }
        asker.execute {
            var result: T? = null
            var problem: String? = null
            try {
                val (client, why) = readyClient(address)
                problem = why
                if (client != null) {
                    sender.submit(Runnable {}).get(5, TimeUnit.SECONDS)
                    result = work(client)
                }
            } catch (e: Exception) {
                problem = e.message ?: "The server did not answer."
            }
            val r = result
            val p = problem
            main(Runnable { done(r, p) })
        }
    }

    /**
     * The connected client for [address], waiting up to [CONNECT_WAIT_MS] for a handshake that is still going on (a
     * question asked just after a file is shown). When there is none, the second part says why.
     */
    private fun readyClient(address: LspSettings.Address): Pair<LspClient?, String?> {
        val end = System.currentTimeMillis() + CONNECT_WAIT_MS
        while (true) {
            var waiting = false
            var why: String? = null
            synchronized(lock) {
                val s = servers[address]
                when {
                    s != null && s.phase == Phase.READY && s.client?.alive == true -> return s.client to null
                    s != null && s.phase == Phase.CONNECTING -> waiting = true
                    else -> why = "Not connected to $address${s?.message?.let { ": $it" } ?: ""}."
                }
            }
            if (!waiting) return null to why
            if (System.currentTimeMillis() >= end) return null to "Still connecting to $address."
            Thread.sleep(25)
        }
    }

    /**
     * Connects to [address], shakes hands, says what the server offers, and disconnects (the Test button of the settings
     * page). [done] gets a summary or a sentence about what failed, on the main thread.
     */
    fun probe(address: LspSettings.Address, done: (String?, String?) -> Unit) {
        asker.execute {
            var summary: String? = null
            var problem: String? = null
            try {
                val client = LspClient(LspConnection.open(address.host, address.port))
                try {
                    summary = describe(client.initialize())
                } finally {
                    client.close()
                }
            } catch (e: Exception) {
                problem = e.message ?: "Could not connect."
            }
            val s = summary
            val p = problem
            main(Runnable { done(s, p) })
        }
    }

    private companion object {
        const val RETRY_MS = 3_000L
        const val CONNECT_WAIT_MS = 8_000L
    }
}
