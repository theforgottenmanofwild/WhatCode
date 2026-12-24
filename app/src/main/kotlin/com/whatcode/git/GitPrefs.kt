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

    const val DEFAULT_PULL_MODE = "merge"
    const val DEFAULT_CONTEXT = 3
    const val MIN_CONTEXT = 0
    const val MAX_CONTEXT = 100
    const val DEFAULT_IGNORE_SPACE = false
    const val DEFAULT_LAYOUT = 0
    const val DEFAULT_CHANGE_BARS = true

    /** The ways to pull, with the words the menus show. */
    val PULL_CHOICES = listOf("merge" to "Merge (default)", "rebase" to "Rebase", "ff-only" to "Fast-forward only")
    val PULL_MODES = PULL_CHOICES.map { it.first }.toSet()

    val CONTEXT_PRESETS = listOf(0, 3, 10, 25, 100)

    /** The words for each value of [LAYOUT], in the order of the values. */
    val LAYOUT_LABELS = listOf("By the width of the screen", "Lines under each other", "Side by side")

    /** Every key of [FILE], for Return to default. */
    val KEYS = listOf(PULL_MODE, CONTEXT, IGNORE_SPACE, LAYOUT, CHANGE_BARS)
}
