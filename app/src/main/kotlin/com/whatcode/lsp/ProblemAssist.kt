package com.whatcode.lsp

/**
 * What the problem card and the problem list offer when something can answer a question about a problem. Set by the
 * screen; [LspEditor] does nothing with it while it is null or not [ready].
 */
interface ProblemAssist {

    /** True when the assistant is turned on, so that the card and the list offer it. */
    val ready: Boolean

    /** Asks about [problem]; [inThisFile] is true when it is in the file on screen. */
    fun fix(problem: Problems.Listed, inThisFile: Boolean)
}
