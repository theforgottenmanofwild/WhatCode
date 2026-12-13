package com.whatcode.lsp

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The servers the app starts itself, as the editor uses them: [LspScheduler] says which run, this keeps each running
 * one told about its files, puts the answers and problems of several servers of one file together, and respects the
 * feature switches. [connect] starts a server and gives the connection to it (it may block; it is called on a
 * background thread). No Android here (unit tested with a server on the computer).
 */
class ManagedServers(
    private val defs: () -> List<ServerDef>,
    private val settings: () -> LspServerSettings,
    private val installed: (String) -> Boolean,
    roots: LspRoots,
    private val connect: (LspScheduler.Key, ServerDef) -> LspConnection,
    private val main: (Runnable) -> Unit,
    now: () -> Long = { System.currentTimeMillis() },
) : ServerSet {
    @Volatile override var listener: LspManager.Listener? = null

    /** Makes the changes a server asks for (a fix that edits files while it runs); returns whether they were made. Called on a reading thread. */
    @Volatile override var applyEdit: (Map<String, List<RangeEdit>>) -> Boolean = { false }

    private class Doc(val language: String, val path: String, var text: String)

    private class Running(val key: LspScheduler.Key, val client: LspClient) {
        val opened = HashSet<String>()
    }

    /** For each server and file, how many times its problems were asked for, so only the latest answer is used. */
    private val pulls = java.util.concurrent.ConcurrentHashMap<String, Int>()

    // Never held while the scheduler is called: the scheduler calls back into this class while it holds its own lock.
    private val lock = Any()
    private val docs = LinkedHashMap<String, Doc>()
    private val running = HashMap<LspScheduler.Key, Running>()
    private val problems = HashMap<String, LinkedHashMap<String, List<Diagnostic>>>()
    private val sender = Executors.newSingleThreadExecutor { r -> Thread(r, "lsp-managed-send").apply { isDaemon = true } }
    private val worker = Executors.newCachedThreadPool { r -> Thread(r, "lsp-managed").apply { isDaemon = true } }

    private val scheduler = LspScheduler(
        servers = { defs().map { it.spec } },
        enabled = { id -> usable(id) },
        roots = roots,
        launcher = object : LspScheduler.Launcher {
            override fun start(key: LspScheduler.Key, spec: ServerSpec, callbacks: LspScheduler.Callbacks) = launch(key, callbacks)
        },
        limits = { settings().limits() },
        startTimeoutMs = { settings().startTimeoutSeconds(it) * 1000L },
        now = now,
        loose = { settings().looseFiles },
    ).also { it.onChange = { tellState() } }

    private fun def(id: String) = defs().firstOrNull { it.id == id }

    /** Whether the server's program was installed by the app. */
    override fun isInstalled(id: String): Boolean = installed(id)

    private fun usable(id: String): Boolean {
        val d = def(id) ?: return false
        return settings().enabled(id, d.defaultEnabled) && installed(id)
    }

    /** True when some installed and switched on server serves [language]. */
    override fun handles(language: String): Boolean = defs().any { language in it.spec.languages && usable(it.id) }

    fun statuses(): List<LspScheduler.Status> = scheduler.statuses()

    // ------------------------------------------------------------------ files

    override fun fileShown(uri: String, language: String, text: String) {
        val path = realPath(uri) ?: return
        val known = synchronized(lock) { docs[uri] }
        if (known != null && known.language != language) fileClosed(uri)
        var different = false
        synchronized(lock) {
            val d = docs[uri]
            if (d == null) docs[uri] = Doc(language, path, text) else if (d.text != text) {
                d.text = text
                different = true
            }
        }
        if (different) {
            sendToOpened(uri) { it.change(uri, text) }
            pullFor(uri)
        }
        val keys = scheduler.fileShown(uri, path, language)
        synchronized(lock) { for (k in keys) running[k]?.let { openOn(it, uri) } }
    }

    override fun changed(uri: String, text: String) {
        synchronized(lock) { (docs[uri] ?: return).text = text }
        sendToOpened(uri) { it.change(uri, text) }
        pullFor(uri)
    }

    override fun saved(uri: String, text: String) {
        synchronized(lock) { (docs[uri] ?: return).text = text }
        sendToOpened(uri) { it.save(uri, text) }
        pullFor(uri)
    }

    override fun fileClosed(uri: String) {
        synchronized(lock) {
            docs.remove(uri) ?: return
            problems.remove(uri)
            for (r in running.values) if (r.opened.remove(uri)) send { r.client.close(uri) }
        }
        scheduler.fileClosed(uri)
    }

    override fun retain(uris: Set<String>) {
        val gone = synchronized(lock) { docs.keys.filter { it !in uris } }
        gone.forEach { fileClosed(it) }
    }

    /** Call now and then: idle servers stop and ones that do not start are given up. */
    override fun tick() = scheduler.tick()

    /** The choices or the installed servers may have changed. */
    override fun settingsChanged() {
        scheduler.settingsChanged()
        val all = synchronized(lock) { docs.map { it.key to it.value } }
        for ((uri, d) in all) {
            val keys = scheduler.fileShown(uri, d.path, d.language)
            synchronized(lock) { for (k in keys) running[k]?.let { openOn(it, uri) } }
        }
    }

    /** Starts the failed or stopped servers of [uri] again. */
    override fun retry(uri: String) = scheduler.serversFor(uri).forEach { scheduler.retry(it.key) }

    /** Stops one server because the person asked for it; it stays stopped until [restart] or [retry]. */
    fun stop(key: LspScheduler.Key) = scheduler.stopServer(key)

    fun restart(key: LspScheduler.Key) {
        scheduler.stopServer(key)
        scheduler.retry(key)
    }

    override fun shutdown() {
        scheduler.shutdown()
        synchronized(lock) {
            docs.clear()
            problems.clear()
        }
        sender.shutdown()
        worker.shutdown()
    }

    private fun send(work: () -> Unit) {
        if (!sender.isShutdown) sender.execute { runCatching(work) }
    }

    private fun sendToOpened(uri: String, work: (LspClient) -> Unit) {
        synchronized(lock) { for (r in running.values) if (uri in r.opened) send { work(r.client) } }
    }

    /** Call with the lock held. */
    private fun openOn(r: Running, uri: String) {
        val d = docs[uri] ?: return
        if (!r.opened.add(uri)) return
        val text = d.text
        send { r.client.open(uri, LspSettings.languageId(d.language), text) }
        pull(r, uri)
    }

    private fun pullFor(uri: String) {
        synchronized(lock) { for (r in running.values) if (uri in r.opened) pull(r, uri) }
    }

    /** Asks a server that says nothing by itself for the problems of [uri], after what was sent to it before. */
    private fun pull(r: Running, uri: String) {
        val id = r.key.serverId
        if (!ServerQuirks.pullsDiagnostics(id)) return
        val ticket = "$id $uri"
        val mine = pulls.merge(ticket, 1) { a, b -> a + b } ?: 1
        send {
            if (worker.isShutdown) return@send
            worker.execute {
                val list = runCatching { r.client.pullDiagnostics(uri) }.getOrNull() ?: return@execute
                if (pulls[ticket] == mine) found(id, uri, list)
            }
        }
    }

    // ------------------------------------------------------------------ one server

    private inner class Session(val key: LspScheduler.Key) : LspScheduler.Handle {
        @Volatile var stopped = false
        @Volatile var connection: LspConnection? = null
        @Volatile var client: LspClient? = null

        override fun stop() {
            stopped = true
            val c = client
            val raw = connection
            drop(this)
            if (!worker.isShutdown) worker.execute { runCatching { c?.close() ?: raw?.close() } }
            else Thread { runCatching { c?.close() ?: raw?.close() } }.apply { isDaemon = true }.start()
        }
    }

    private fun launch(key: LspScheduler.Key, callbacks: LspScheduler.Callbacks): LspScheduler.Handle {
        val session = Session(key)
        worker.execute {
            try {
                val d = def(key.serverId) ?: throw LspException("This server is not known.")
                val connection = connect(key, d)
                session.connection = connection
                if (session.stopped) {
                    connection.close()
                    return@execute
                }
                val client = LspClient(connection)
                client.onDiagnostics = { uri, list -> if (!session.stopped) found(key.serverId, uri, list) }
                client.onProgress = { if (!session.stopped) tellState() }
                client.onRefresh = { kind -> if (!session.stopped) listener?.let { main(Runnable { it.refresh(kind) }) } }
                client.onApplyEdit = { changes -> applyEdit(changes) }
                connection.onConfiguration = { section -> ServerQuirks.configuration(key.serverId, key.root, section) }
                connection.onClosed = { why ->
                    if (!session.stopped) {
                        drop(session)
                        callbacks.exited(why)
                    }
                }
                val options = settings().initOptions(key.serverId).takeIf { it.isNotEmpty() }?.let { Json.parse(it) }
                client.initialize(
                    settings().startTimeoutSeconds(key.serverId) * 1000L, Lsp.fileUri(key.root),
                    ServerQuirks.initOptions(key.serverId, options),
                )
                // Some servers read a few settings from the client only after they started (code lens, for TypeScript).
                ServerQuirks.pushedSettings(key.serverId)?.let { client.changeConfiguration(it) }
                session.client = client
                synchronized(lock) {
                    if (session.stopped) return@execute
                    val r = Running(key, client)
                    running[key] = r
                    for ((uri, doc) in docs) if (serves(d, doc, key.root)) openOn(r, uri)
                }
                callbacks.ready()
                tellState()
            } catch (e: Exception) {
                runCatching { session.connection?.close() }
                if (!session.stopped) callbacks.exited(explainFailure(e.message))
            }
        }
        return session
    }

    private fun serves(d: ServerDef, doc: Doc, root: String): Boolean =
        doc.language in d.spec.languages && doc.path.startsWith(root.trimEnd('/') + "/")

    private fun drop(session: Session) {
        val changed = ArrayList<Pair<String, List<Diagnostic>>>()
        synchronized(lock) {
            val r = running[session.key] ?: return
            if (r.client !== session.client) return
            running.remove(session.key)
            for (uri in r.opened) {
                val byServer = problems[uri] ?: continue
                if (byServer.remove(session.key.serverId) != null) changed.add(uri to merged(uri))
            }
        }
        for ((uri, list) in changed) tellProblems(uri, list)
    }

    // ------------------------------------------------------------------ what the servers say

    private fun found(serverId: String, uri: String, list: List<Diagnostic>) {
        if (!settings().feature(serverId, LspServerSettings.Feature.DIAGNOSTICS)) return
        val all = synchronized(lock) {
            if (uri !in docs) return
            problems.getOrPut(uri) { LinkedHashMap() }[serverId] = list
            merged(uri)
        }
        tellProblems(uri, all)
    }

    private fun merged(uri: String): List<Diagnostic> = problems[uri]?.values?.flatten().orEmpty()

    private fun tellProblems(uri: String, list: List<Diagnostic>) {
        listener?.let { main(Runnable { it.diagnostics(uri, list) }) }
    }

    private fun tellState() {
        listener?.let { main(Runnable { it.stateChanged() }) }
    }

    private fun clientsFor(uri: String): List<Pair<String, LspClient>> {
        val order = scheduler.serversFor(uri).map { it.key }
        return synchronized(lock) { order.mapNotNull { k -> running[k]?.let { k.serverId to it.client } } }
    }

    /** Where the servers of [uri] stand, taken together: ready as soon as one is. */
    override fun state(uri: String): LspManager.State {
        val all = scheduler.serversFor(uri)
        if (all.isEmpty()) return LspManager.State(LspManager.Phase.OFF, null, null, null)
        val clients = clientsFor(uri)
        if (clients.isNotEmpty()) {
            fun any(f: LspServerSettings.Feature?, has: (LspClient.Capabilities) -> Boolean) =
                clients.any { (id, c) -> (f == null || settings().feature(id, f)) && has(c.capabilities) }
            val caps = LspClient.Capabilities(
                completion = any(LspServerSettings.Feature.COMPLETION) { it.completion },
                hover = any(LspServerSettings.Feature.HOVER) { it.hover },
                definition = any(null) { it.definition },
                formatting = any(LspServerSettings.Feature.FORMATTING) { it.formatting },
                rename = any(null) { it.rename },
                triggers = clients.filter { settings().feature(it.first, LspServerSettings.Feature.COMPLETION) }
                    .flatMap { it.second.capabilities.triggers }.toSet(),
                serverName = null,
                codeAction = any(LspServerSettings.Feature.CODE_ACTIONS) { it.codeAction },
                codeActionResolve = any(LspServerSettings.Feature.CODE_ACTIONS) { it.codeActionResolve },
                signatureHelp = any(LspServerSettings.Feature.SIGNATURE) { it.signatureHelp },
                signatureTriggers = clients.filter { settings().feature(it.first, LspServerSettings.Feature.SIGNATURE) }
                    .flatMap { it.second.capabilities.signatureTriggers }.toSet(),
                signatureRetriggers = clients.filter { settings().feature(it.first, LspServerSettings.Feature.SIGNATURE) }
                    .flatMap { it.second.capabilities.signatureRetriggers }.toSet(),
                references = any(LspServerSettings.Feature.NAVIGATION) { it.references },
                typeDefinition = any(LspServerSettings.Feature.NAVIGATION) { it.typeDefinition },
                implementation = any(LspServerSettings.Feature.NAVIGATION) { it.implementation },
                documentSymbol = any(LspServerSettings.Feature.NAVIGATION) { it.documentSymbol },
                rangeFormatting = any(LspServerSettings.Feature.FORMATTING) { it.rangeFormatting },
                commands = clients.flatMap { it.second.capabilities.commands }.toSet(),
                documentHighlight = any(LspServerSettings.Feature.NAVIGATION) { it.documentHighlight },
                semanticFull = any(LspServerSettings.Feature.SEMANTIC_TOKENS) { it.semanticFull },
                semanticDelta = any(LspServerSettings.Feature.SEMANTIC_TOKENS) { it.semanticDelta },
                semanticRange = any(LspServerSettings.Feature.SEMANTIC_TOKENS) { it.semanticRange },
                inlayHint = any(LspServerSettings.Feature.INLAY_HINTS) { it.inlayHint },
                inlayHintResolve = any(LspServerSettings.Feature.INLAY_HINTS) { it.inlayHintResolve },
                codeLens = any(LspServerSettings.Feature.CODE_LENS) { it.codeLens },
                codeLensResolve = any(LspServerSettings.Feature.CODE_LENS) { it.codeLensResolve },
                workspaceSymbol = any(LspServerSettings.Feature.NAVIGATION) { it.workspaceSymbol },
                workspaceSymbolResolve = any(LspServerSettings.Feature.NAVIGATION) { it.workspaceSymbolResolve },
                callHierarchy = any(LspServerSettings.Feature.HIERARCHY) { it.callHierarchy },
                typeHierarchy = any(LspServerSettings.Feature.HIERARCHY) { it.typeHierarchy },
                selectionRange = any(LspServerSettings.Feature.SELECTION_RANGES) { it.selectionRange },
                foldingRange = any(LspServerSettings.Feature.FOLDING) { it.foldingRange },
                documentLink = any(LspServerSettings.Feature.LINKS) { it.documentLink },
                documentLinkResolve = any(LspServerSettings.Feature.LINKS) { it.documentLinkResolve },
            )
            val names = all.filter { s -> clients.any { it.first == s.key.serverId } }.joinToString { it.name }
            return LspManager.State(LspManager.Phase.READY, null, names, caps)
        }
        val waiting = all.firstOrNull { it.phase == LspScheduler.Phase.STARTING || it.phase == LspScheduler.Phase.QUEUED }
        if (waiting != null) return LspManager.State(LspManager.Phase.CONNECTING, waiting.message, waiting.name, null)
        val failed = all.firstOrNull { it.phase == LspScheduler.Phase.FAILED } ?: all.first()
        return LspManager.State(LspManager.Phase.FAILED, failed.message ?: "It is not running.", failed.name, null)
    }

    /** What the running servers of [uri] are busy with (such as `Indexing 40%`), or null when they are idle. */
    override fun busy(uri: String): String? = clientsFor(uri).firstNotNullOfOrNull { it.second.progressText() }

    /**
     * Each server of [uri], whether or not it runs, with what it can do and which of its switches are off, in order of
     * preference (see [ServerOverview]). Where [clientsFor] only has the ones that run, this also lists one that is
     * waiting for a place, starting or failed, so a person can see why a file has less than they expect.
     */
    override fun overview(uri: String): List<ServerOverview.Entry> {
        val choices = settings()
        return scheduler.serversFor(uri).map { st ->
            val client = synchronized(lock) { running[st.key]?.client }
            ServerOverview.entry(st.name, st.phase, st.message, client?.capabilities) { choices.feature(st.key.serverId, it) }
        }
    }

    /**
     * Asks every running server of [uri] that [supports] the question and has [feature] switched on, in order of
     * preference; only the first of them when [firstOnly] (formatting and renaming change the text). [combine] makes
     * one answer of theirs. [done] is called on the main thread.
     */
    override fun <T> ask(
        uri: String,
        feature: LspServerSettings.Feature?,
        supports: (LspClient.Capabilities) -> Boolean,
        firstOnly: Boolean,
        work: (LspClient) -> T,
        combine: (List<T>) -> T?,
        done: (T?, String?) -> Unit,
    ) = askClients({ clientsFor(uri) }, feature, supports, firstOnly, work, combine, done)

    /**
     * Like [ask], for a question about the whole project of [uri] and not about one file: every running server of the
     * project is asked, those that serve [uri] first and then the others (a CSS server and a TypeScript server of one
     * project each know their own symbols). The project is the root of each server that serves [uri], and every server
     * running under the folder [workspace] that is open in the editor, when there is one.
     */
    override fun <T> askProject(
        uri: String,
        workspace: String?,
        feature: LspServerSettings.Feature?,
        supports: (LspClient.Capabilities) -> Boolean,
        work: (LspClient) -> T,
        combine: (List<T>) -> T?,
        done: (T?, String?) -> Unit,
    ) = askClients({ projectClients(uri, workspace) }, feature, supports, false, work, combine, done)

    /** The running servers of the project of [uri]: first those of the file itself in order of preference, then the other servers of the same roots or of the open folder. */
    private fun projectClients(uri: String, workspace: String?): List<Pair<String, LspClient>> {
        val own = scheduler.serversFor(uri).map { it.key }
        val roots = own.map { it.root }.toSet()
        val folder = workspace?.trimEnd('/')?.takeIf { it.isNotEmpty() }
        return synchronized(lock) {
            val first = own.mapNotNull { k -> running[k]?.let { Triple(k, k.serverId, it.client) } }
            val others = running.entries
                .filter { (k, _) -> own.none { it == k } && (k.root in roots || (folder != null && (k.root == folder || k.root.startsWith("$folder/")))) }
                .sortedWith(compareBy({ it.key.root }, { it.key.serverId }))
                .map { (k, r) -> Triple(k, k.serverId, r.client) }
            (first + others).map { it.second to it.third }
        }
    }

    private fun <T> askClients(
        clients: () -> List<Pair<String, LspClient>>,
        feature: LspServerSettings.Feature?,
        supports: (LspClient.Capabilities) -> Boolean,
        firstOnly: Boolean,
        work: (LspClient) -> T,
        combine: (List<T>) -> T?,
        done: (T?, String?) -> Unit,
    ) {
        worker.execute {
            var result: T? = null
            var problem: String? = null
            try {
                sender.submit(Runnable {}).get(5, TimeUnit.SECONDS)
                var fit = clients().filter { (id, c) -> (feature == null || settings().feature(id, feature)) && supports(c.capabilities) }
                if (firstOnly) fit = fit.take(1)
                val answers = ArrayList<T>()
                for ((_, client) in fit) {
                    try {
                        answers.add(work(client))
                    } catch (e: Exception) {
                        problem = e.message ?: "The server did not answer."
                    }
                }
                if (answers.isNotEmpty()) {
                    result = combine(answers)
                    problem = null
                } else if (fit.isEmpty()) {
                    problem = "No language server is ready for this."
                }
            } catch (e: Exception) {
                problem = e.message ?: "The server did not answer."
            }
            val r = result
            val p = problem
            main(Runnable { done(r, p) })
        }
    }

    companion object {
        /**
         * A sentence for why a server did not start. The words every JSON-RPC server puts before its own message are
         * dropped, and the one failure with a known cure says what to do.
         */
        fun explainFailure(message: String?): String {
            val text = message?.trim().orEmpty().replace(Regex("^Request \\S+ failed with message:\\s*"), "")
            if (text.isEmpty()) return "The server could not be started."
            if ("valid TypeScript installation" in text) {
                return "This server needs TypeScript 6, and TypeScript 7 has no tsserver. Open Settings > Tools > Language servers, " +
                    "tap this server, then Check for update and Update."
            }
            return text
        }

        /** The path of a file a server on this phone can be given, or null for a file that has only a made up address. */
        fun realPath(uri: String): String? = Lsp.pathOf(uri)?.takeIf { !it.startsWith("/document/") }
    }
}
