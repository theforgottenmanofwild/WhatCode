package com.whatcode.git

/** The saved choices of the git screens: one file, so a settings backup holds them. No Android here. */
object GitPrefs {
    const val FILE = "git"

    /** How Pull brings the other commits in: `merge`, `rebase` or `ff-only`. */
    const val PULL_MODE = "pull_mode"
    const val CONTEXT = "diff_context"
    const val IGNORE_SPACE = "diff_ignore_space"

    /** 0 chooses by the width of the screen, 1 is lines under each other, 2 is side by side. */
    const val LAYOUT = "diff_layout"

    /** Bars beside the lines of the editor that differ from the last commit. */
    const val CHANGE_BARS = "change_bars"

    val PULL_MODES = setOf("merge", "rebase", "ff-only")
}
