package com.whatcode.termuxfiles

import com.whatcode.terminal.FsClash
import com.whatcode.terminal.FsFailure
import com.whatcode.terminal.FsResult

/** The plain rules of changing things in the Termux files screen. No Android here (unit tested). */
object TermuxChanges {

    /** What a run over several things came to: those that worked, with their answers, and the failure that ended it. */
    class Outcome<I, O>(val done: List<Pair<I, O>>, val failure: FsFailure?, val failed: I?, val skipped: Int)

    /**
     * Does [step] for one thing after another, each once the one before has answered. The first failure ends the run,
     * except for a taken name when [skipTaken] is set, which only leaves that one out. [cancelled] is asked before
     * each step.
     */
    fun <I, O> inTurn(
        items: List<I>,
        cancelled: () -> Boolean,
        skipTaken: Boolean,
        step: (I, (FsResult<O>) -> Unit) -> Unit,
        finished: (Outcome<I, O>) -> Unit,
    ) {
        val done = ArrayList<Pair<I, O>>()
        var skipped = 0
        fun next(index: Int) {
            if (index >= items.size || cancelled()) {
                finished(Outcome(done, null, null, skipped))
                return
            }
            val item = items[index]
            step(item) { result ->
                when {
                    result is FsResult.Ok -> {
                        done.add(item to result.value)
                        next(index + 1)
                    }
                    result is FsResult.Failed && skipTaken && result.failure.code == "exists" -> {
                        skipped++
                        next(index + 1)
                    }
                    else -> finished(Outcome(done, (result as FsResult.Failed).failure, item, skipped))
                }
            }
        }
        next(0)
    }

    /**
     * How one thing is pasted. A copy into the folder it is already in makes a second one beside it; otherwise the
     * [chosen] way is used, and with none (skip) the server is told to refuse a taken name.
     */
    fun clashFor(source: String, folder: String, move: Boolean, chosen: FsClash): FsClash =
        if (!move && TermuxPaths.parent(source) == folder) FsClash.KEEP_BOTH else chosen

    /** How many of [sources] would meet a name among [names], the things already in [folder]. */
    fun taken(sources: List<String>, folder: String, names: Set<String>): Int =
        sources.count { TermuxPaths.parent(it) != folder && it.substringAfterLast('/') in names }

    /** True when [path] is [dir] or inside it. */
    fun isInside(path: String, dir: String): Boolean = path == dir || path.startsWith(dir.trimEnd('/') + "/")
}
