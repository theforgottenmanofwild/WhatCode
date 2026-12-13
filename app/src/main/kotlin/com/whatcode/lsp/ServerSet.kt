package com.whatcode.lsp

/**
 * What the editor asks of the language servers the app starts: told about the files, asked questions, and listened to.
 * [ManagedServers] is the one for this phone; [RoutedServers] puts it together with the ones that run on a server over
 * SSH. No Android here.
 */
interface ServerSet {
    var listener: LspManager.Listener?

    /** Makes the changes a server asks for (a fix that edits files while it runs); returns whether they were made. Called on a reading thread. */
    var applyEdit: (Map<String, List<RangeEdit>>) -> Boolean

    fun isInstalled(id: String): Boolean
    fun handles(language: String): Boolean

    fun fileShown(uri: String, language: String, text: String)
    fun changed(uri: String, text: String)
    fun saved(uri: String, text: String)
    fun fileClosed(uri: String)
    fun retain(uris: Set<String>)

    fun tick()
    fun settingsChanged()
    fun retry(uri: String)
    fun shutdown()

    fun state(uri: String): LspManager.State
    fun busy(uri: String): String?
    fun overview(uri: String): List<ServerOverview.Entry>

    fun <T> ask(
        uri: String,
        feature: LspServerSettings.Feature?,
        supports: (LspClient.Capabilities) -> Boolean,
        firstOnly: Boolean,
        work: (LspClient) -> T,
        combine: (List<T>) -> T?,
        done: (T?, String?) -> Unit,
    )

    fun <T> askProject(
        uri: String,
        workspace: String?,
        feature: LspServerSettings.Feature?,
        supports: (LspClient.Capabilities) -> Boolean,
        work: (LspClient) -> T,
        combine: (List<T>) -> T?,
        done: (T?, String?) -> Unit,
    )
}
