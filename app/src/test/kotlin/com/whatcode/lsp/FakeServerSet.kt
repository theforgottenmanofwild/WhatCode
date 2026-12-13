package com.whatcode.lsp

/** A [ServerSet] that only writes down what it was asked, for the tests of what sits in front of one. */
class FakeServerSet(private val name: String = "fake", val log: MutableList<String> = mutableListOf()) : ServerSet {
    override var listener: LspManager.Listener? = null
    override var applyEdit: (Map<String, List<RangeEdit>>) -> Boolean = { false }
    var handled = true

    override fun isInstalled(id: String): Boolean = true.also { log.add("$name installed $id") }
    override fun handles(language: String): Boolean = handled.also { log.add("$name handles $language") }
    override fun fileShown(uri: String, language: String, text: String) { log.add("$name shown $uri $language $text") }
    override fun changed(uri: String, text: String) { log.add("$name changed $uri $text") }
    override fun saved(uri: String, text: String) { log.add("$name saved $uri $text") }
    override fun fileClosed(uri: String) { log.add("$name closed $uri") }
    override fun retain(uris: Set<String>) { log.add("$name retain ${uris.sorted()}") }
    override fun tick() { log.add("$name tick") }
    override fun settingsChanged() { log.add("$name settings") }
    override fun retry(uri: String) { log.add("$name retry $uri") }
    override fun shutdown() { log.add("$name shutdown") }

    override fun state(uri: String): LspManager.State {
        log.add("$name state $uri")
        return LspManager.State(LspManager.Phase.OFF, null, name, null)
    }

    override fun busy(uri: String): String? = null.also { log.add("$name busy $uri") }
    override fun overview(uri: String): List<ServerOverview.Entry> = emptyList<ServerOverview.Entry>().also { log.add("$name overview $uri") }

    override fun <T> ask(
        uri: String, feature: LspServerSettings.Feature?, supports: (LspClient.Capabilities) -> Boolean, firstOnly: Boolean,
        work: (LspClient) -> T, combine: (List<T>) -> T?, done: (T?, String?) -> Unit,
    ) {
        log.add("$name ask $uri")
        done(null, name)
    }

    override fun <T> askProject(
        uri: String, workspace: String?, feature: LspServerSettings.Feature?, supports: (LspClient.Capabilities) -> Boolean,
        work: (LspClient) -> T, combine: (List<T>) -> T?, done: (T?, String?) -> Unit,
    ) {
        log.add("$name askProject $uri $workspace")
        done(null, name)
    }
}
