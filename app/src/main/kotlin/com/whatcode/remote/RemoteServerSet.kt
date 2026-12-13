package com.whatcode.remote

import com.whatcode.lsp.Lsp
import com.whatcode.lsp.LspRoots
import com.whatcode.lsp.ServerSet
import java.util.concurrent.ConcurrentHashMap

/**
 * The language servers of one server over SSH, as the editor uses them. Finding a file's project root needs the names
 * in the folders above it, and on a server that means the network: so a file is first given to [io] to read those
 * folders, and only then (back on the main thread, through [main]) to the servers [inner], which find the root from
 * what was read. What changes in the meantime is not lost: the text told to the servers is the latest one. No Android
 * here (unit tested).
 */
class RemoteServerSet(
    private val inner: ServerSet,
    private val listings: RemoteListings,
    private val workspace: () -> String?,
    private val io: (Runnable) -> Unit,
    private val main: (Runnable) -> Unit,
) : ServerSet by inner {

    private class Waiting(val language: String, @Volatile var text: String)

    private val waiting = ConcurrentHashMap<String, Waiting>()

    override fun fileShown(uri: String, language: String, text: String) {
        val path = Lsp.pathOf(uri) ?: return
        if (listings.names(LspRoots.parent(path)) != null) {
            waiting.remove(uri)
            inner.fileShown(uri, language, text)
            return
        }
        val known = waiting[uri]
        if (known != null) {
            known.text = text
            return
        }
        waiting[uri] = Waiting(language, text)
        io(Runnable {
            listings.load(path, workspace())
            main(Runnable {
                // Gone again (closed, or no longer open) while the folders were read: nothing to start.
                val w = waiting.remove(uri) ?: return@Runnable
                inner.fileShown(uri, w.language, w.text)
            })
        })
    }

    override fun changed(uri: String, text: String) {
        waiting[uri]?.text = text
        inner.changed(uri, text)
    }

    override fun saved(uri: String, text: String) {
        waiting[uri]?.text = text
        inner.saved(uri, text)
    }

    override fun fileClosed(uri: String) {
        waiting.remove(uri)
        inner.fileClosed(uri)
    }

    override fun retain(uris: Set<String>) {
        waiting.keys.retainAll(uris)
        inner.retain(uris)
    }

    override fun retry(uri: String) {
        listings.clear()
        inner.retry(uri)
    }

    override fun shutdown() {
        waiting.clear()
        inner.shutdown()
    }
}
