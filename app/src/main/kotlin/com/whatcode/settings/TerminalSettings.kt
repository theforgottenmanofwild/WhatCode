package com.whatcode.settings

/** Where [TerminalSettings] keeps its values; the app's saved preferences, or a map in the tests. */
interface ValueStore {
    fun get(key: String): Any?

    /** Saves a Boolean, an Int or a String; null removes the value. */
    fun put(key: String, value: Any?)
}

/** Every choice of the Settings > Tools > Terminal page, with its default and limits. No Android here (unit tested). */
class TerminalSettings(private val store: ValueStore) {

    enum class Ask(val key: String) { UNASKED("unasked"), YES("yes"), LATER("later"), NEVER("never") }
    enum class Backend(val key: String, val label: String) {
        BUILTIN("builtin", "Built-in (Alpine Linux)"), TERMUX("termux", "Termux")
    }
    enum class NewTab(val key: String, val label: String) {
        CURRENT("current", "The current folder"), PROJECT("project", "The project root"), HOME("home", "Home folder")
    }
    enum class CursorChoice(val key: String, val label: String) { BLOCK("block", "Block"), UNDERLINE("underline", "Underline"), BAR("bar", "Bar") }
    enum class Colors(val key: String, val label: String) { EDITOR("editor", "Follow the editor"), DARK("dark", "Dark"), LIGHT("light", "Light") }
    enum class Bell(val key: String, val label: String) { NONE("none", "Nothing"), VIBRATE("vibrate", "Vibrate"), FLASH("flash", "Flash") }

    private fun flag(key: String, def: Boolean) = store.get(key) as? Boolean ?: def
    private fun number(key: String, def: Int, range: IntRange) = (store.get(key) as? Int)?.takeIf { it in range } ?: def
    private fun text(key: String) = store.get(key) as? String

    var enabled: Boolean
        get() = flag("enabled", true)
        set(v) = store.put("enabled", v)

    var backend: Backend
        get() = Backend.values().firstOrNull { it.key == text("backend") } ?: Backend.BUILTIN
        set(v) = store.put("backend", v.key)

    var ask: Ask
        get() = Ask.values().firstOrNull { it.key == text("ask") } ?: Ask.UNASKED
        set(v) = store.put("ask", v.key)

    /** Whether the question about wanting a terminal may be shown at this start. */
    val shouldAsk: Boolean get() = enabled && (ask == Ask.UNASKED || ask == Ask.LATER)

    /** Seconds a session is kept with the app closed; 0 means it is never ended for that. */
    var keepSeconds: Int
        get() = number("keep_seconds", 1800, KEEP_RANGE)
        set(v) = store.put("keep_seconds", v.coerceIn(KEEP_RANGE))

    /** Whether a notification and a foreground service keep sessions, servers and jobs running after the app is left. */
    var keepAlive: Boolean
        get() = flag("keep_alive", true)
        set(v) = store.put("keep_alive", v)

    /** The shell to run, or "" for Termux's own. */
    var shell: String
        get() = text("shell")?.takeIf { isShell(it) } ?: ""
        set(v) = store.put("shell", v.trim().takeIf { isShell(it) } ?: "")

    var newTab: NewTab
        get() = NewTab.values().firstOrNull { it.key == text("new_tab") } ?: NewTab.CURRENT
        set(v) = store.put("new_tab", v.key)

    var fontSize: Int
        get() = number("font_size", 13, FONT_RANGE)
        set(v) = store.put("font_size", v.coerceIn(FONT_RANGE))

    var scrollback: Int
        get() = number("scrollback", 2000, SCROLLBACK_RANGE)
        set(v) = store.put("scrollback", v.coerceIn(SCROLLBACK_RANGE))

    var cursor: CursorChoice
        get() = CursorChoice.values().firstOrNull { it.key == text("cursor") } ?: CursorChoice.BLOCK
        set(v) = store.put("cursor", v.key)

    var cursorBlink: Boolean
        get() = flag("cursor_blink", true)
        set(v) = store.put("cursor_blink", v)

    var colors: Colors
        get() = Colors.values().firstOrNull { it.key == text("colors") } ?: Colors.EDITOR
        set(v) = store.put("colors", v.key)

    var extraKeys: Boolean
        get() = flag("extra_keys", true)
        set(v) = store.put("extra_keys", v)

    /** The keys of the extra row, in the order of [ALL_KEYS]. */
    var keys: List<String>
        get() = text("keys")?.split(' ')?.filter { it in ALL_KEYS } ?: DEFAULT_KEYS
        set(v) {
            // The keys that stay keep their place; new ones follow.
            val now = keys
            val kept = now.filter { it in v } + ALL_KEYS.filter { it in v && it !in now }
            store.put("keys", kept.joinToString(" "))
        }

    /** Puts the keys of the row in the order [typed] names them; false unless it names each of them once. */
    fun order(typed: String): Boolean {
        val names = typed.trim().uppercase().split(Regex("\\s+"))
        val now = keys
        if (names.size != now.size || names.toSet() != now.map { it.uppercase() }.toSet()) return false
        store.put("keys", names.map { name -> now.first { it.uppercase() == name } }.joinToString(" "))
        return true
    }

    var mouse: Boolean
        get() = flag("mouse", true)
        set(v) = store.put("mouse", v)

    var bracketedPaste: Boolean
        get() = flag("bracketed_paste", true)
        set(v) = store.put("bracketed_paste", v)

    var haptic: Boolean
        get() = flag("haptic", false)
        set(v) = store.put("haptic", v)

    var bell: Bell
        get() = Bell.values().firstOrNull { it.key == text("bell") } ?: Bell.VIBRATE
        set(v) = store.put("bell", v.key)

    /** The quick panel's height as a share of the editor screen, in percent. */
    var panelHeight: Int
        get() = number("panel_height", 40, PANEL_RANGE)
        set(v) = store.put("panel_height", v.coerceIn(PANEL_RANGE))

    var panelReopen: Boolean
        get() = flag("panel_reopen", true)
        set(v) = store.put("panel_reopen", v)

    /** State, not a setting: how the panel was left. */
    var panelLastHeight: Int
        get() = number("panel_last_height", 0, PANEL_RANGE)
        set(v) = store.put("panel_last_height", v.coerceIn(PANEL_RANGE))

    var panelLastOpen: Boolean
        get() = flag("panel_last_open", false)
        set(v) = store.put("panel_last_open", v)

    /** The height the panel opens with. */
    val openingPanelHeight: Int get() = if (panelReopen && panelLastHeight != 0) panelLastHeight else panelHeight

    fun setPanelDefault(percent: Int) {
        panelHeight = percent
        store.put("panel_last_height", null)
    }

    fun askAgain() = store.put("ask", null)

    /** Puts every choice back; the answer to the first question stays, and nothing in Termux is touched. */
    fun reset() {
        for (key in SETTING_KEYS + listOf("panel_last_height", "panel_last_open")) store.put(key, null)
    }

    companion object {
        const val FILE = "terminal"
        val KEEP_RANGE = 0..7 * 24 * 3600
        val FONT_RANGE = 6..40
        val SCROLLBACK_RANGE = 0..50_000
        val PANEL_RANGE = 15..80
        val KEEP_PRESETS = listOf(300, 1800, 7200, 0)
        val FONT_PRESETS = listOf(10, 12, 13, 14, 16, 18, 22)
        val SCROLLBACK_PRESETS = listOf(500, 2000, 5000, 10_000)
        val PANEL_PRESETS = listOf(25, 40, 50, 65)

        val ALL_KEYS = listOf(
            "ESC", "TAB", "CTRL", "ALT", "UP", "DOWN", "LEFT", "RIGHT", "HOME", "END", "PGUP", "PGDN", "INS", "DEL",
            "-", "/", "|", "~", "PASTE", "F1", "F2", "F3", "F4", "F5", "F6", "F7", "F8", "F9", "F10", "F11", "F12",
        )
        val DEFAULT_KEYS = ALL_KEYS.take(12) + listOf("-", "/", "|")

        val SETTING_KEYS = listOf(
            "enabled", "backend", "keep_seconds", "keep_alive", "shell", "new_tab", "font_size", "scrollback", "cursor", "cursor_blink", "colors",
            "extra_keys", "keys", "mouse", "bracketed_paste", "haptic", "bell", "panel_height", "panel_reopen",
        )

        fun isShell(s: String): Boolean = s.isEmpty() || (s.startsWith("/") && s.length <= 512 && s.none { it < ' ' })

        fun keepLabel(seconds: Int): String = when {
            seconds == 0 -> "Never end them"
            seconds % 3600 == 0 -> "${seconds / 3600} h"
            seconds % 60 == 0 -> "${seconds / 60} min"
            else -> "$seconds s"
        }
    }
}
