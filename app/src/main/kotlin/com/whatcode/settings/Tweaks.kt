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
 * The advanced choices of the screens, servers, tools and updates (plain logic, unit tested). A page shows
 * the ones of its group, the search box and settings backups take all of them from [all].
 */
object Tweaks {
    enum class Group { KEYS, STATUS, TABS, EXPLORER, TRASH, TERMINAL, VIEWER, LSP, TASKS, DEBUG, LAYOUT, PLUGINS, UPDATES }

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

    const val FONT_MONOSPACE = 0
    const val FONT_EDITOR = 1
    const val AS_APPEARANCE = 0
    const val SHOWN = 1

    val TERM_FONT = choice(Group.TERMINAL, "term_font", "Terminal font", "Typeface of the terminal", "Monospace", "Same as the editor", "Serif monospace")
    val TERM_BLINK = number(Group.TERMINAL, "term_blink", "Cursor blink interval", "Time between blinks; 0 keeps the cursor still", 530, 0..2000, listOf(0, 300, 530, 1000), " ms")
    val TERM_BELL_MS = number(Group.TERMINAL, "term_bell_ms", "Visual bell duration", "How long the screen flashes", 120, 30..1000, listOf(60, 120, 300), " ms")
    val TERM_BELL_ALPHA = number(Group.TERMINAL, "term_bell_alpha", "Visual bell strength", "Opacity of the flash, of 255", 85, 20..255, listOf(40, 85, 160))
    val TERM_BANNER = switch(Group.TERMINAL, "term_banner", "Offer to open local servers", "Shows a bar for an address a program prints", true)
    val TERM_SCAN = number(Group.TERMINAL, "term_scan", "Look for an address every", "How often the screen is read for one", 700, 100..5000, listOf(300, 700, 2000), " ms")
    val TERM_REPEAT = switch(Group.TERMINAL, "term_repeat", "Arrow keys repeat while held", "In the extra-keys row of the terminal", false)
    val TERM_KEY_HEIGHT = number(Group.TERMINAL, "term_key_height", "Terminal key height", "Height of the extra keys", 38, 32..64, listOf(38, 44, 52), " dp")
    val TERM_KEY_WIDTH = number(Group.TERMINAL, "term_key_width", "Narrowest terminal key", "Smallest width of an extra key", 44, 32..96, listOf(44, 52, 64), " dp")
    val TERM_KEY_TEXT = number(Group.TERMINAL, "term_key_text", "Terminal key text size", "Size of the words on the extra keys", 13, 10..20, listOf(11, 13, 16), " sp")

    val VIEW_NUMBERS = choice(Group.VIEWER, "view_numbers", "Line numbers in the viewer", "The large-file viewer's number column", "As in Appearance", "On", "Off")
    val VIEW_SYNTAX = choice(Group.VIEWER, "view_syntax", "Syntax colors in the viewer", "Coloring in the large-file viewer", "As in Appearance", "On", "Off")
    val VIEW_SPACING = number(Group.VIEWER, "view_spacing", "Viewer line spacing", "Percent of the font's height; 0 follows Appearance", 0, 0..250, listOf(0, 100, 125, 160), "%")
    val VIEW_DRAWN = number(Group.VIEWER, "view_drawn", "Most characters drawn per line", "Caps what is laid out for one line", 24_000, 1_000..100_000, listOf(8_000, 24_000, 50_000), " characters")
    val VIEW_COPY = number(Group.VIEWER, "view_copy", "Most characters copied", "Longest selection the viewer copies", 1_000_000, 10_000..4_000_000, listOf(100_000, 1_000_000, 2_000_000), " characters")
    val VIEW_LINE_CACHE = number(Group.VIEWER, "view_line_cache", "Lines kept in memory", "Read lines the viewer keeps", 400, 100..5_000, listOf(200, 400, 1000))
    val VIEW_WRAP_CACHE = number(Group.VIEWER, "view_wrap_cache", "Wrapped lines kept in memory", "Laid out lines kept while wrapping", 120, 60..1_000, listOf(60, 120, 300))

    val LSP_MAX_CHARS = number(Group.LSP, "lsp_max_chars", "Longest file sent to a server", "A longer file gets no language server", 3_000_000, 100_000..10_000_000, listOf(1_000_000, 3_000_000, 6_000_000), " characters")
    val LSP_SEND = number(Group.LSP, "lsp_send_delay", "Send changes after", "Wait after typing before the server is told", 400, 50..3000, listOf(150, 400, 1000), " ms")
    val LSP_SIGNATURE = number(Group.LSP, "lsp_signature_delay", "Ask for signature help after", "Wait after typing in a call", 60, 0..2000, listOf(0, 60, 250), " ms")
    val LSP_USES = number(Group.LSP, "lsp_uses_delay", "Look for other uses after", "Wait after the cursor moves", 350, 0..3000, listOf(150, 350, 1000), " ms")
    val LSP_FORMAT = number(Group.LSP, "lsp_format_wait", "Longest wait for formatting", "The file is saved as it is after this", 4_000, 500..30_000, listOf(2_000, 4_000, 10_000), " ms")
    val LSP_CONNECT = number(Group.LSP, "lsp_connect_timeout", "Give up connecting after", "For a server reached over TCP", 5_000, 1_000..60_000, listOf(2_000, 5_000, 15_000), " ms")
    val LSP_TICK = number(Group.LSP, "lsp_tick", "Check for idle servers every", "How often idle servers are looked for", 5_000, 1_000..60_000, listOf(2_000, 5_000, 15_000), " ms")
    val LSP_CARDS = number(Group.LSP, "lsp_cards", "Most problem cards in a popup", "Errors and warnings shown for one tap", 4, 1..20, listOf(2, 4, 8))
    val LSP_LISTED = number(Group.LSP, "lsp_listed", "Longest server list", "Most entries in a list of places, symbols or actions", 300, 50..2_000, listOf(100, 300, 1000))
    val LSP_RESTARTS = number(Group.LSP, "lsp_restarts", "Restarts after crashes", "Restarts allowed within the time below", 3, 0..20, listOf(0, 3, 10))
    val LSP_CRASH_WINDOW = number(Group.LSP, "lsp_crash_window", "Count crashes over", "Time the restart limit looks back", 60, 10..3_600, listOf(30, 60, 300), " s")

    val TASK_OUTPUT = number(Group.TASKS, "task_output", "Task output kept", "Newest output of a background task", 100_000, 20_000..2_000_000, listOf(50_000, 100_000, 500_000), " characters")
    val TASK_POLL = number(Group.TASKS, "task_poll", "Read task output every", "How often a background task is read", 500, 100..5_000, listOf(250, 500, 2000), " ms")
    val TASK_LEASE = number(Group.TASKS, "task_lease", "End an unwatched task after", "Stops a task the app has stopped reading", 120, 30..3_600, listOf(60, 120, 600), " s")

    const val BREAK_UNCAUGHT = 0
    const val BREAK_ALL = 1
    const val BREAK_NONE = 2
    const val OPEN_LOCALS = 0
    const val OPEN_FIRST = 1
    const val OPEN_CHEAP = 2

    val DEBUG_BREAK = choice(Group.DEBUG, "debug_exceptions", "Stop on exceptions", "Used when debugging starts", "Uncaught ones", "All of them", "Never")
    val DEBUG_FRAMES = number(Group.DEBUG, "debug_frames", "Call stack depth", "Most frames read at a stop", 50, 10..500, listOf(20, 50, 200))
    val DEBUG_VARIABLES = number(Group.DEBUG, "debug_variables", "Most variables shown", "Under one scope or value", 100, 10..1_000, listOf(50, 100, 500))
    val DEBUG_PREVIEW = number(Group.DEBUG, "debug_preview", "Value preview length", "Longer values are cut", 300, 40..4_000, listOf(100, 300, 1000), " characters")
    val DEBUG_CONSOLE = number(Group.DEBUG, "debug_console", "Debug output kept", "Newest output of the program", 8_000, 1_000..100_000, listOf(8_000, 30_000, 100_000), " characters")
    val DEBUG_OPEN = choice(Group.DEBUG, "debug_open", "Open by itself at a stop", "Which variables are opened", "Local variables", "The first scope", "Every quick scope", "Nothing")

    val SPLIT_FROM = number(Group.LAYOUT, "split_from", "Split view from a width of", "Window width that fits two tabs", 600, 400..1_600, listOf(480, 600, 840), " dp")
    val DOCK_FROM = number(Group.LAYOUT, "dock_from", "Dock the sidebar from a width of", "Window width that keeps the sidebar open", 840, 600..2_000, listOf(720, 840, 1200), " dp")
    val DOCK_MIN = number(Group.LAYOUT, "dock_min", "Narrowest docked sidebar", "Never narrower than this", 300, 240..480, listOf(260, 300, 360), " dp")
    val DOCK_MAX = number(Group.LAYOUT, "dock_max", "Widest docked sidebar", "The narrowest wins if this is smaller", 380, 240..640, listOf(320, 380, 480), " dp")
    val DOCK_SHARE = number(Group.LAYOUT, "dock_percent", "Docked sidebar share", "Part of the window it takes", 28, 15..45, listOf(20, 28, 35), "%")

    val PLUGIN_STACK = number(Group.PLUGINS, "plugin_stack", "Script stack size", "Used when a plugin next starts", 512, 128..1_024, listOf(256, 512, 1024), " KB")
    val PLUGIN_MAX_TIME = number(Group.PLUGINS, "plugin_max_time", "Highest time limit", "Most a plugin's page may allow for one step", 60_000, 10_000..600_000, listOf(60_000, 120_000, 300_000), " ms")
    val PLUGIN_MAX_MEMORY = number(Group.PLUGINS, "plugin_max_memory", "Highest memory limit", "Most memory a plugin's page may allow", 256, 128..1_024, listOf(256, 512, 1024), " MB")
    val PLUGIN_MAX_CALLS = number(Group.PLUGINS, "plugin_max_calls", "Highest call limit", "Most calls a second a page may allow", 2_000, 500..10_000, listOf(2_000, 5_000, 10_000))

    const val CHANNEL_INSTALLED = 0
    const val CHANNEL_STABLE = 1
    const val CHANNEL_NIGHTLY = 2

    val UPDATE_CHANNEL = choice(Group.UPDATES, "update_channel", "Release channel", "Which builds are offered", "The installed one", "Stable", "Nightly")
    val UPDATE_AWAY = number(Group.UPDATES, "update_away", "Check again after being away", "Needs the check when the app opens", 10, 1..1_440, listOf(10, 60, 360, 1440), " min")

    val all: List<Tweak> by lazy {
        listOf(
            REPEAT_DELAY, REPEAT_EVERY, KEY_WIDTH, KEY_HEIGHT, KEY_TEXT, KEY_CORNER, KEY_HAPTIC, MODIFIERS,
            STATUS_POSITION, STATUS_COUNT, STATUS_LANGUAGE, STATUS_ENDING, STATUS_ENCODING, SCOPE_MAX, SCOPE_DELAY, ENDING_DELAY,
            TAB_ALWAYS, TAB_WIDTH, TAB_TEXT, TAB_MARK,
            PULL_START, PULL_FAR, MAX_BOOKMARKS, MAX_RECENT,
            TRASH_DAYS, TRASH_MB,
            TERM_FONT, TERM_BLINK, TERM_BELL_MS, TERM_BELL_ALPHA, TERM_BANNER, TERM_SCAN, TERM_REPEAT,
            TERM_KEY_HEIGHT, TERM_KEY_WIDTH, TERM_KEY_TEXT,
            VIEW_NUMBERS, VIEW_SYNTAX, VIEW_SPACING, VIEW_DRAWN, VIEW_COPY, VIEW_LINE_CACHE, VIEW_WRAP_CACHE,
            LSP_MAX_CHARS, LSP_SEND, LSP_SIGNATURE, LSP_USES, LSP_FORMAT, LSP_CONNECT, LSP_TICK, LSP_CARDS, LSP_LISTED, LSP_RESTARTS, LSP_CRASH_WINDOW,
            TASK_OUTPUT, TASK_POLL, TASK_LEASE,
            DEBUG_BREAK, DEBUG_FRAMES, DEBUG_VARIABLES, DEBUG_PREVIEW, DEBUG_CONSOLE, DEBUG_OPEN,
            SPLIT_FROM, DOCK_FROM, DOCK_MIN, DOCK_MAX, DOCK_SHARE,
            PLUGIN_STACK, PLUGIN_MAX_TIME, PLUGIN_MAX_MEMORY, PLUGIN_MAX_CALLS,
            UPDATE_CHANNEL, UPDATE_AWAY,
        )
    }

    fun of(group: Group): List<Tweak> = all.filter { it.group == group }

    fun byKey(key: String): Tweak? = all.firstOrNull { it.key == key }
}
