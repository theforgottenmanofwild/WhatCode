package com.whatcode.lsp

/**
 * What the small controllers that draw a server's answers over the text (semantic colours, inlay hints, code lens)
 * need from [LspEditor]: which file is on screen, whether a server is ready for it, a way to send the typing first, a
 * counter that changes with the text, and a way to ask the servers (never on the main thread; the answer comes back on it).
 */
internal interface LspLink {
    /** The file on screen, or null when it has no server to talk to. */
    fun file(): LspEditor.Ident?

    /** What the servers of the file on screen can do, or null while none is ready. */
    fun ready(): LspClient.Capabilities?

    /** Sends the typing to the servers now, so what is asked is about the text on screen. */
    fun flush()

    /** Changes every time the person changes the text. An answer that was asked for at another count is out of date. */
    fun version(): Int

    /** Asks the first server of the file that has [feature] switched on and can do what [supports] says; [done] gets the answer, or the reason there is none. */
    fun <T> ask(
        feature: LspServerSettings.Feature,
        supports: (LspClient.Capabilities) -> Boolean,
        work: (LspClient) -> T,
        done: (T?, String?) -> Unit,
    )

    /**
     * Like [ask], but every server of the file that can do it is asked, and what they list is joined into one list (code
     * lens comes from the language server and from the linter alike). A link that has no better way asks the first only.
     */
    fun <T> askAll(
        feature: LspServerSettings.Feature,
        supports: (LspClient.Capabilities) -> Boolean,
        work: (LspClient) -> List<T>,
        done: (List<T>?, String?) -> Unit,
    ) = ask(feature, supports, work, done)
}
