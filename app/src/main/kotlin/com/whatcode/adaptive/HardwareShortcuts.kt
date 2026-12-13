package com.whatcode.adaptive

/** Where a shortcut works. The terminal gets every key that is not meant for the app, so it keeps its own F keys. */
enum class Where { ANYWHERE, EDITOR }

/** What a shortcut does: run a command of the palette's registry, or show the tab with this number (from 1; 9 is the last). */
sealed interface Target {
    data class Command(val id: String) : Target
    data class Tab(val number: Int) : Target
}

class HardwareShortcut(val chord: Chord, val target: Target, val where: Where)

/**
 * The shortcuts of a hardware keyboard that go to the command registry, so that anything registered there can have one
 * and the palette shows the keys beside it. The Ctrl+letter shortcuts of the editor stay with the key bar
 * ([TAKEN_CTRL_KEYS] lists them, and a test keeps that list the same as the key bar's); the ones here use F keys, Alt
 * with a number, and Ctrl+Alt, none of which the editor, the terminal or the palette use. No Android here (unit tested).
 */
object HardwareShortcuts {

    private fun command(key: String, id: String, where: Where, ctrl: Boolean = false, alt: Boolean = false, shift: Boolean = false) =
        HardwareShortcut(Chord(key, ctrl, alt, shift), Target.Command(id), where)

    val ALL: List<HardwareShortcut> = buildList {
        // Running and debugging, with the keys that most editors use.
        add(command("F5", "menu.run", Where.EDITOR))
        add(command("F5", "menu.debug.stop", Where.EDITOR, shift = true))
        add(command("F6", "menu.debug.start", Where.EDITOR))
        add(command("F8", "menu.debug.continue", Where.EDITOR))
        add(command("F9", "menu.debug.breakpoint", Where.EDITOR))
        add(command("F10", "menu.debug.over", Where.EDITOR))
        add(command("F11", "menu.debug.into", Where.EDITOR))
        add(command("F11", "menu.debug.out", Where.EDITOR, shift = true))
        // The sidebar, search and the files.
        add(command("B", "app.sidebar", Where.ANYWHERE, ctrl = true, alt = true))
        add(command("E", "panel.FILES", Where.ANYWHERE, ctrl = true, alt = true))
        add(command("F", "panel.SEARCH", Where.ANYWHERE, ctrl = true, alt = true))
        add(command("R", "search.replace", Where.ANYWHERE, ctrl = true, alt = true))
        add(command("G", "panel.GIT", Where.ANYWHERE, ctrl = true, alt = true))
        add(command("N", "menu.new", Where.ANYWHERE, ctrl = true, alt = true))
        add(command("O", "menu.open", Where.ANYWHERE, ctrl = true, alt = true))
        add(command("S", "menu.saveas", Where.ANYWHERE, ctrl = true, alt = true))
        // Alt and a number: that tab, as in a browser.
        for (n in 1..9) add(HardwareShortcut(Chord(n.toString(), alt = true), Target.Tab(n), Where.EDITOR))
    }

    private val byChord: Map<Chord, HardwareShortcut> = ALL.associateBy { it.chord }

    fun find(chord: Chord): HardwareShortcut? = byChord[chord]

    /** The keys written beside a command in the palette, or null when it has none. */
    fun labelFor(commandId: String): String? =
        ALL.firstOrNull { (it.target as? Target.Command)?.id == commandId }?.chord?.label()

    /**
     * The keys that go with Ctrl on their own already, with or without Shift: the editor's shortcuts, the palette's and
     * the terminal's. Written as the key bar reads them, with `ENTER`, `TAB` and `SPACE` for those keys.
     */
    val TAKEN_CTRL_KEYS: Set<String> = setOf(
        "S", "F", "H", "Z", "Y", "A", "C", "X", "V", "D", "K", "L", "J", "ENTER", "]", "[", "}", "{", "9", "0", "/", "G", "Q",
        "O", "B", "N", "-", "M", "E", "T", "P", ".", "SPACE", "U", "R", "I", "W", "TAB", "`",
    )
}

/** What a key press should do, for the editor's window to carry out. */
sealed interface Routed {
    object Ignore : Routed
    data class RunCommand(val id: String) : Routed
    data class ShowTab(val index: Int) : Routed
}

/** Decides what a chord does in the situation the window is in. No Android here (unit tested). */
object ShortcutRouter {

    fun route(chord: Chord, editorShowing: Boolean, terminalFocused: Boolean, tabCount: Int): Routed {
        val shortcut = HardwareShortcuts.find(chord) ?: return Routed.Ignore
        if (shortcut.where == Where.EDITOR && (!editorShowing || terminalFocused)) return Routed.Ignore
        return when (val target = shortcut.target) {
            is Target.Command -> Routed.RunCommand(target.id)
            is Target.Tab -> when {
                tabCount < 2 -> Routed.Ignore
                target.number == 9 -> Routed.ShowTab(tabCount - 1)
                target.number <= tabCount -> Routed.ShowTab(target.number - 1)
                else -> Routed.Ignore
            }
        }
    }
}
