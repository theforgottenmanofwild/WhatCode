package com.whatcode.editor

import com.whatcode.lsp.InlayChip
import com.whatcode.lsp.LensChip
import com.whatcode.lsp.ProblemMark

/**
 * What the editor tells a screen that reacts to the text as a language server would: a tap on the text, a mouse resting
 * on it, the text scrolling, the cursor moving and a character being typed. Every call is made on the main thread.
 */
internal interface EditorHooks {
    /**
     * The finger lifted after a short touch. [offset] is the place in the text, or -1 when the touch was beside the
     * text (past the end of a line, or on the line numbers). [again] is true for the second tap of a double tap.
     */
    fun tapped(offset: Int, again: Boolean) {}

    /** The touch was on the words a problem shows at the end of its line. */
    fun tappedProblem(mark: ProblemMark) {}

    /** The touch was on an inlay hint written after the end of a line (or on the `+3` chip that stands for several). */
    fun tappedHint(chip: InlayChip) {}

    /** The touch was on a code lens written after the end of a line (or on the `+2` chip that stands for several). */
    fun tappedLens(chip: LensChip) {}

    /** A mouse or a pen is over [offset] (-1 when it is not over text, or has gone). */
    fun hovered(offset: Int) {}

    /** The text scrolled. */
    fun scrolled() {}

    /** The cursor or the selection moved. */
    fun cursorMoved() {}

    /**
     * The stretches of the text that a language server knows around the cursor, in any order (see
     * [SelectionExpander.expand]); empty when there are none yet. It must answer at once, and never ask.
     */
    fun selectionRanges(): List<SelectionExpander.Range> = emptyList()

    /** [typed] was put in the text (a backspace is the character `\b`). */
    fun typed(typed: Char) {}
}
