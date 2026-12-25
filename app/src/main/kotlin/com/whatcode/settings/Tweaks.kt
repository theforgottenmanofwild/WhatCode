package com.whatcode.settings

/**
 * One advanced number, switch or choice. It is always saved as a whole number: 0 or 1 for a switch, and the place in
 * [choices] for a choice.
 */
class Tweak(
    val group: Tweaks.Group,
    val key: String,
    val title: String,
    val about: String,
    val default: Int,
    val range: IntRange,
    val presets: List<Int> = emptyList(),
    val unit: String = "",
    val isSwitch: Boolean = false,
    val choices: List<String> = emptyList(),
) {
    fun show(value: Int): String = "%,d".format(value) + unit
}

/**
 * The advanced choices of the key rows, tabs, status bar and file explorer (plain logic, unit tested). A page shows
 * the ones of its group, the search box and settings backups take all of them from [all].
 */
object Tweaks {
    enum class Group { KEYS, STATUS, TABS, EXPLORER, TRASH }

    /** The saved file, on the device and in a backup. */
    const val FILE = "tweaks"

    const val HAPTIC_AS_TERMINAL = 0
    const val HAPTIC_ON = 1
    const val MODIFIERS_THREE = 0
    const val MODIFIERS_TWO = 1
    const val MODIFIERS_HOLD = 2

    private fun number(
        group: Group, key: String, title: String, about: String, default: Int, range: IntRange,
        presets: List<Int>, unit: String = "",
    ) = Tweak(group, key, title, about, default, range, presets, unit)

    private fun switch(group: Group, key: String, title: String, about: String, on: Boolean) =
        Tweak(group, key, title, about, if (on) 1 else 0, 0..1, isSwitch = true)

    private fun choice(group: Group, key: String, title: String, about: String, vararg names: String) =
        Tweak(group, key, title, about, 0, 0..names.lastIndex, choices = names.toList())

    val REPEAT_DELAY = number(Group.KEYS, "key_repeat_delay", "Hold before a key repeats", "How long an arrow key is held before it repeats", 380, 100..2000, listOf(250, 380, 600), " ms")
    val REPEAT_EVERY = number(Group.KEYS, "key_repeat_every", "Time between repeats", "How fast a held key repeats", 55, 20..500, listOf(35, 55, 100), " ms")
    val KEY_WIDTH = number(Group.KEYS, "key_width", "Key width", "Width of the extra keys", 50, 48..96, listOf(48, 50, 64), " dp")
    val KEY_HEIGHT = number(Group.KEYS, "key_height", "Key height", "Height of each row of extra keys", 48, 48..72, listOf(48, 56, 64), " dp")
    val KEY_TEXT = number(Group.KEYS, "key_text", "Key text size", "Size of the words on the extra keys", 15, 10..22, listOf(13, 15, 18), " sp")
    val KEY_CORNER = number(Group.KEYS, "key_corner", "Key corner radius", "How round the extra keys are", 8, 0..24, listOf(0, 8, 16), " dp")
    val KEY_HAPTIC = choice(Group.KEYS, "key_haptic", "Vibrate on a key tap", "Haptic feedback of the extra keys", "As in the Terminal settings", "On", "Off")
    val MODIFIERS = choice(Group.KEYS, "key_modifiers", "SHFT, CTRL and ALT", "How the modifier keys stay on", "Next key, then locked", "Next key only", "Only while held")

    val STATUS_POSITION = switch(Group.STATUS, "status_position", "Line and column", "Cursor position in the status bar", true)
    val STATUS_COUNT = switch(Group.STATUS, "status_count", "Number of characters", "Character count in the status bar", true)
    val STATUS_LANGUAGE = switch(Group.STATUS, "status_language", "Language", "Language name in the status bar", true)
    val STATUS_ENDING = switch(Group.STATUS, "status_ending", "Line ending", "LF or CRLF in the status bar", true)
    val STATUS_ENCODING = switch(Group.STATUS, "status_encoding", "Encoding", "Character encoding in the status bar", true)
    val SCOPE_MAX = number(Group.STATUS, "scope_max", "Longest text that shows a scope", "Scope is left out of longer files", 200_000, 10_000..2_000_000, listOf(50_000, 200_000, 500_000), " characters")
    val SCOPE_DELAY = number(Group.STATUS, "scope_delay", "Read the scope again after", "Wait after typing before the scope is read", 250, 0..3000, listOf(100, 250, 1000), " ms")
    val ENDING_DELAY = number(Group.STATUS, "ending_delay", "Check line endings again after", "Wait after a line break is edited", 150, 0..3000, listOf(0, 150, 500), " ms")

    val TAB_ALWAYS = switch(Group.TABS, "tab_always", "Always show tab bar", "Shows the tab bar with a single file open", false)
    val TAB_WIDTH = number(Group.TABS, "tab_max_width", "Widest tab name", "Longer file names are shortened", 170, 80..400, listOf(120, 170, 260), " dp")
    val TAB_TEXT = number(Group.TABS, "tab_text", "Tab text size", "Size of the names on the tabs", 13, 10..20, listOf(11, 13, 16), " sp")
    val TAB_MARK = number(Group.TABS, "tab_mark", "Tab indicator height", "Line under the tab that is showing", 2, 1..6, listOf(1, 2, 4), " dp")

    val PULL_START = number(Group.EXPLORER, "pull_start", "Pull to refresh starts after", "Drag before the refresh line shows", 12, 4..48, listOf(8, 12, 24), " dp")
    val PULL_FAR = number(Group.EXPLORER, "pull_far", "Pull to refresh triggers after", "Drag that reads the folder again", 80, 49..240, listOf(64, 80, 128), " dp")
    val MAX_BOOKMARKS = number(Group.EXPLORER, "max_bookmarks", "Most bookmarks", "Bookmarked folders and files that are kept", 50, 5..500, listOf(20, 50, 100))
    val MAX_RECENT = number(Group.EXPLORER, "max_recent", "Most recent files", "Recently opened files that are kept", 20, 1..200, listOf(10, 20, 50))

    val TRASH_DAYS = number(Group.TRASH, "trash_days", "Delete from Trash after", "Days an item stays in Trash; 0 keeps it", 0, 0..3650, listOf(0, 7, 30, 90), " days")
    val TRASH_MB = number(Group.TRASH, "trash_mb", "Largest Trash size", "Oldest items go first; 0 is no limit", 0, 0..1_000_000, listOf(0, 500, 2000, 10_000), " MB")

    val all: List<Tweak> by lazy {
        listOf(
            REPEAT_DELAY, REPEAT_EVERY, KEY_WIDTH, KEY_HEIGHT, KEY_TEXT, KEY_CORNER, KEY_HAPTIC, MODIFIERS,
            STATUS_POSITION, STATUS_COUNT, STATUS_LANGUAGE, STATUS_ENDING, STATUS_ENCODING, SCOPE_MAX, SCOPE_DELAY, ENDING_DELAY,
            TAB_ALWAYS, TAB_WIDTH, TAB_TEXT, TAB_MARK,
            PULL_START, PULL_FAR, MAX_BOOKMARKS, MAX_RECENT,
            TRASH_DAYS, TRASH_MB,
        )
    }

    fun of(group: Group): List<Tweak> = all.filter { it.group == group }

    fun byKey(key: String): Tweak? = all.firstOrNull { it.key == key }
}
