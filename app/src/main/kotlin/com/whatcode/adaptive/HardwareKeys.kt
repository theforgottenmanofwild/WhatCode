package com.whatcode.adaptive

import android.view.KeyEvent
import com.whatcode.palette.Command

/**
 * Carries out the shortcuts of [HardwareShortcuts] for the window that gets the key presses first. What a shortcut does
 * is decided by [ShortcutRouter]; this only reads the key event, finds the command that is there just now and runs it.
 * A key whose command is not there (Step over with nothing being debugged) is not used up, so it reaches the editor
 * or the terminal as before.
 */
class HardwareKeys(private val host: Host) {

    interface Host {
        /** The "Keyboard shortcuts" switch of the Typing settings. */
        fun enabled(): Boolean

        /** The editor is on screen, and not the file explorer, a terminal or Termux files. */
        fun editorShowing(): Boolean

        fun terminalFocused(): Boolean

        fun tabCount(): Int

        fun showTab(index: Int)

        fun showEditor()

        /** The command with this id as the palette lists it now, or null. */
        fun command(id: String): Command?

        fun failed(what: String, e: Exception)
    }

    /** The key whose press was used up, so that its repeats and its release are used up too. */
    private var heldKey = 0

    /** Returns true when the key press was used up. */
    fun dispatch(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            heldKey = 0
            val run = resolve(event) ?: return false
            heldKey = event.keyCode
            try {
                run()
            } catch (e: Exception) {
                host.failed("Running the shortcut ${Chord.of(event.keyCode, event.metaState)?.label()}", e)
            }
            return true
        }
        if (heldKey != 0 && event.keyCode == heldKey) {
            if (event.action == KeyEvent.ACTION_UP) heldKey = 0
            return true
        }
        return false
    }

    private fun resolve(event: KeyEvent): (() -> Unit)? {
        if (!host.enabled()) return null
        val chord = Chord.of(event.keyCode, event.metaState) ?: return null
        val routed = ShortcutRouter.route(chord, host.editorShowing(), host.terminalFocused(), host.tabCount())
        return when (routed) {
            Routed.Ignore -> null
            is Routed.ShowTab -> ({ host.showTab(routed.index) })
            is Routed.RunCommand -> host.command(routed.id)?.let { command ->
                {
                    if (command.needsEditor) host.showEditor()
                    command.run()
                }
            }
        }
    }
}
