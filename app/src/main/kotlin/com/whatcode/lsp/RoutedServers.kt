package com.whatcode.lsp

import java.util.concurrent.ConcurrentHashMap

/**
 * The servers of the editor in two places: the ones this phone starts, and for each saved connection the ones started
 * on that server over SSH. A file belongs to one of them by how it was last shown: [fileShown] with a connection puts
 * it on that server, without one on the phone, and everything else about the file (its changes, its questions, its
 * state) follows that. A path that is open both on the phone and on a server goes with the one shown last. The
 * [remote] factory makes the set of a connection the first time it is needed, and gives null when there is none.
 * No Android here (unit tested).
 */
class RoutedServers(
    private val local: ServerSet,
    private val remote: (String) -> ServerSet?,
) : ServerSet {

    private val lock = Any()
    private val sets = ConcurrentHashMap<String, ServerSet>()
    private val routes = ConcurrentHashMap<String, String>()

    @Volatile override var listener: LspManager.Listener? = null
        set(value) {
            field = value
            local.listener = value
            sets.values.forEach { it.listener = value }
        }

    @Volatile override var applyEdit: (Map<String, List<RangeEdit>>) -> Boolean = { false }
        set(value) {
            field = value
            local.applyEdit = value
            sets.values.forEach { it.applyEdit = value }
        }

    private fun remoteSet(connection: String): ServerSet? = sets[connection] ?: synchronized(lock) {
        sets[connection] ?: remote(connection)?.also {
            it.listener = listener
            it.applyEdit = applyEdit
            sets[connection] = it
        }
    }

    private fun setFor(uri: String): ServerSet = routes[uri]?.let { sets[it] } ?: local

    /** Whether some server serves [language] for a file of [connection] (null: of this phone). */
    fun handles(language: String, connection: String?): Boolean =
        if (connection == null) local.handles(language) else remoteSet(connection)?.handles(language) ?: false

    /** A file is on screen; [connection] is the saved connection whose server holds it, or null for a file of this phone. */
    fun fileShown(uri: String, language: String, text: String, connection: String?) {
        val old = routes[uri]
        if (old != null && old != connection) sets[old]?.fileClosed(uri)
        if (connection == null) {
            routes.remove(uri)
            local.fileShown(uri, language, text)
            return
        }
        val set = remoteSet(connection) ?: return
        if (old == null) local.fileClosed(uri)
        routes[uri] = connection
        set.fileShown(uri, language, text)
    }

    override fun fileShown(uri: String, language: String, text: String) = fileShown(uri, language, text, null)

    override fun isInstalled(id: String): Boolean = local.isInstalled(id)

    override fun handles(language: String): Boolean = local.handles(language)

    override fun changed(uri: String, text: String) = setFor(uri).changed(uri, text)

    override fun saved(uri: String, text: String) = setFor(uri).saved(uri, text)

    override fun fileClosed(uri: String) {
        val set = setFor(uri)
        routes.remove(uri)
        set.fileClosed(uri)
    }

    override fun retain(uris: Set<String>) {
        routes.keys.retainAll(uris)
        local.retain(uris)
        sets.values.forEach { it.retain(uris) }
    }

    override fun tick() {
        local.tick()
        sets.values.forEach { it.tick() }
    }

    override fun settingsChanged() {
        local.settingsChanged()
        sets.values.forEach { it.settingsChanged() }
    }

    override fun retry(uri: String) = setFor(uri).retry(uri)

    override fun shutdown() {
        routes.clear()
        local.shutdown()
        sets.values.forEach { it.shutdown() }
        sets.clear()
    }

    override fun state(uri: String): LspManager.State = setFor(uri).state(uri)

    override fun busy(uri: String): String? = setFor(uri).busy(uri)

    override fun overview(uri: String): List<ServerOverview.Entry> = setFor(uri).overview(uri)

    override fun <T> ask(
        uri: String,
        feature: LspServerSettings.Feature?,
        supports: (LspClient.Capabilities) -> Boolean,
        firstOnly: Boolean,
        work: (LspClient) -> T,
        combine: (List<T>) -> T?,
        done: (T?, String?) -> Unit,
    ) = setFor(uri).ask(uri, feature, supports, firstOnly, work, combine, done)

    override fun <T> askProject(
        uri: String,
        workspace: String?,
        feature: LspServerSettings.Feature?,
        supports: (LspClient.Capabilities) -> Boolean,
        work: (LspClient) -> T,
        combine: (List<T>) -> T?,
        done: (T?, String?) -> Unit,
    ) = setFor(uri).askProject(uri, workspace, feature, supports, work, combine, done)
}
