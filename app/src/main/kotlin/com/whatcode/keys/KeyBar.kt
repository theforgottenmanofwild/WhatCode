package com.whatcode.keys

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.whatcode.editor.CodeEditText
import com.whatcode.editor.EditOps
import com.whatcode.editor.Family
import com.whatcode.editor.Lang
import com.whatcode.editor.SymbolDialog
import com.whatcode.editor.TagWrap
import com.whatcode.editor.TextTool
import com.whatcode.editor.TextToolRunner
import com.whatcode.editor.snippets.SnippetRunner
import com.whatcode.palette.Command
import com.whatcode.plugins.ui.PluginKey
import com.whatcode.plugins.ui.Surface
import com.whatcode.settings.EditorSettings
import com.whatcode.settings.TweakSettings
import com.whatcode.settings.Tweaks
import com.whatcode.terminal.terminalSettings
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.KeyView

/** What the key rows need from the screen they sit on. */
interface KeyActions {
    fun save()
    /** Opens the find bar; with [replace], its replace row too. */
    fun openFind(replace: Boolean = false)

    /** Closes the find bar if it is open and returns true; returns false if there was nothing to close. */
    fun closeFind(): Boolean

    /** The comment markers of the open file's language: (start, end), with an empty end for line comments. */
    fun commentSyntax(): Pair<String, String>?

    /** Closes the open tab (asking first if it has unsaved changes). */
    fun closeTab()

    /** Moves to the next tab (1) or the previous one (-1), wrapping round. */
    fun switchTab(step: Int)

    /** Shows or hides the indent guides, and saves the choice. */
    fun toggleIndentGuides()

    /** Shows or hides the column ruler, and saves the choice. */
    fun toggleRuler()

    /** Opens Markdown/HTML preview for the active tab. */
    fun previewFile()

    /** Runs the open file: preview, web view or a command in the terminal. */
    fun runFile()

    /** Toggles read-only lock on the active tab. */
    fun toggleReadOnly()

    /** Compares the active tab buffer against the saved file on disk. */
    fun compareWithSaved()

    /** Opens the command palette (Ctrl+Shift+P). */
    fun openCommandPalette()
}

/**
 * Two rows of extra keys above the keyboard. Each row scrolls sideways on its own, and what is in them
 * (and in which order) can be changed from the menu (Edit keys) or from Settings > Tools > Code editor > Key Editor.
 *
 * SHFT, CTRL and ALT are sticky: tap once for the next key only, tap again to lock, a third time to release.
 * Keys act when tapped, so a row can be scrolled by dragging. Arrow and line-move keys repeat while held.
 */
class KeyBar(
    private val activity: Activity,
    private val editor: CodeEditText,
    private val colorBar: Int,
    private val colorKey: Int,
    private val colorText: Int,
    private val colorAccent: Int,
    private val actions: KeyActions,
) {
    private companion object {
        const val CTRL = 0
        const val ALT = 1
        const val SHIFT = 2
        const val LEFT = 0
        const val RIGHT = 1
        const val UP = 2
        const val DOWN = 3
    }

    private val palette by lazy { AppTheme.palette(activity) }
    private val colorLockedText: Int get() = palette.lockedText
    private val ui = Handler(Looper.getMainLooper())
    private val prefs = activity.getSharedPreferences("keys", Context.MODE_PRIVATE)
    private val settings = EditorSettings(activity)
    private val terminal = terminalSettings(activity)

    private val tweaks = TweakSettings(activity)

    /** The advanced choices the rows were last built with. */
    private var builtWith = look()

    private fun look(): List<Int> = Tweaks.of(Tweaks.Group.KEYS).map { tweaks[it] }

    /** The language of the open file; with "keys by language" on, it decides which rows are shown. */
    private var language: Lang? = null

    /** Per modifier: 0 = off, 1 = next key only, 2 = locked. */
    private val mods = IntArray(3)
    private val modViews = Array(3) { ArrayList<TextView>() }
    private val undoKeys = ArrayList<TextView>()
    private val redoKeys = ArrayList<TextView>()

    private val rows: List<MutableList<String>> = KeyLayout.rowsFor(prefs, null, false)
    private val rowLayouts = listOf(LinearLayout(activity), LinearLayout(activity))

    val view: LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(colorBar)
        setPadding(dp(4), dp(3), dp(4), dp(3))
    }

    // Declared above init, which calls rebuild() and so reads them.
    private var pluginKeys: List<Surface<PluginKey>> = emptyList()
    var onPluginKey: (Surface<PluginKey>) -> Unit = {}

    init {
        for (i in 0..1) {
            val scroll = HorizontalScrollView(activity).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                // A faded edge says that there are more keys that way.
                isHorizontalFadingEdgeEnabled = true
                setFadingEdgeLength(dp(24))
                addView(rowLayouts[i])
            }
            view.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        }
        rebuild()
    }

    // ------------------------------------------------------------------ keys of plugins

    /** The buttons of plugins follow the person's own keys in the second row; the saved layout is not touched. */
    fun setPluginKeys(keys: List<Surface<PluginKey>>) {
        if (keys.map { it.item } == pluginKeys.map { it.item }) return
        pluginKeys = keys
        rebuild()
    }

    private fun pluginKey(s: Surface<PluginKey>): TextView {
        val k = s.item
        val icon = k.icon?.let { name -> Icon.values().firstOrNull { it.name.equals(name, ignoreCase = true) } }
        val label = if (icon == null) k.label else ""
        val view = key(label, "${k.description} (${s.plugin.name})") { onPluginKey(s) }
        if (icon != null) view.setIcon(icon, colorText) else if (label.length > 3) view.textSize = 12f
        return view
    }

    // ------------------------------------------------------------------ layout store

    /** Re-reads the saved layout, e.g. after it was changed from Settings, and redraws the rows if they changed. */
    fun reload() {
        val fresh = KeyLayout.rowsFor(prefs, language, settings.keysByLanguage)
        if (fresh[0] == rows[0] && fresh[1] == rows[1] && look() == builtWith) return
        if (look() != builtWith) mods.fill(0)
        rows[0].clear()
        rows[0].addAll(fresh[0])
        rows[1].clear()
        rows[1].addAll(fresh[1])
        rebuild()
    }

    /** The open file changed language: shows that language's keys when "keys by language" is on. */
    fun setLanguage(lang: Lang) {
        if (language?.name == lang.name) return
        language = lang
        reload()
    }

    private fun rebuild() {
        builtWith = look()
        for (i in 0 until view.childCount) {
            val row = view.getChildAt(i)
            row.layoutParams = row.layoutParams.also { it.height = dp(tweaks[Tweaks.KEY_HEIGHT]) }
        }
        for (l in modViews) l.clear()
        undoKeys.clear()
        redoKeys.clear()
        for (i in 0..1) {
            rowLayouts[i].removeAllViews()
            for (id in rows[i]) {
                val k = makeKey(id) ?: continue
                rowLayouts[i].addView(k, LinearLayout.LayoutParams(dp(tweaks[Tweaks.KEY_WIDTH]), ViewGroup.LayoutParams.MATCH_PARENT))
            }
        }
        for (s in pluginKeys) rowLayouts[1].addView(pluginKey(s), LinearLayout.LayoutParams(dp(tweaks[Tweaks.KEY_WIDTH]), ViewGroup.LayoutParams.MATCH_PARENT))
        paintMods()
        refreshStates()
    }

    // ------------------------------------------------------------------ building keys

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    private fun corner(): Float = tweaks[Tweaks.KEY_CORNER].toFloat()

    private fun toast(msg: String) = Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()

    private fun makeKey(id: String): TextView? {
        if (id.startsWith("t:")) {
            val s = id.substring(2)
            if (s.isEmpty()) return null
            return key(if (s.isBlank()) "␣" else s, "Insert $s") { insertText(s) }
        }
        when (id) {
            "shift" -> return modKey(SHIFT, "SHFT")
            "ctrl" -> return modKey(CTRL, "CTRL")
            "alt" -> return modKey(ALT, "ALT")
        }
        val act = keyAction(id) ?: return null
        return when (id) {
            "tab" -> key(Icon.TAB, "Tab (with SHFT: outdent)", action = act)
            "find" -> key(Icon.FIND, "Find and replace", action = act)
            "undo" -> key(Icon.UNDO, "Undo", action = act).also { undoKeys.add(it) }
            "redo" -> key(Icon.REDO, "Redo", action = act).also { redoKeys.add(it) }
            "up" -> key(Icon.UP, "Up", repeat = true, action = act)
            "down" -> key(Icon.DOWN, "Down", repeat = true, action = act)
            "left" -> key(Icon.PREVIOUS, "Left", repeat = true, action = act)
            "right" -> key(Icon.NEXT, "Right", repeat = true, action = act)
            "save" -> key(Icon.SAVE, "Save", action = act)
            "esc" -> key("ESC", "Escape", releases = false, action = act)
            "movedown" -> key(Icon.MOVE_DOWN, "Move line down", repeat = true, action = act)
            "moveup" -> key(Icon.MOVE_UP, "Move line up", repeat = true, action = act)
            "copydown" -> key(Icon.COPY_DOWN, "Copy line down", action = act)
            "comment" -> key("//", "Toggle comment", action = act)
            "goto" -> key("Go", "Go to line", action = act)
            "symbol" -> key("Fn", "Go to symbol", action = act)
            "bookmark" -> key(Icon.BOOKMARK, "Add or remove a bookmark", action = act)
            "nextmark" -> key(Icon.BOOKMARK_NEXT, "Next bookmark", action = act)
            "prevmark" -> key(Icon.BOOKMARK_PREVIOUS, "Previous bookmark", action = act)
            "back" -> key("<-", "Back to where you jumped from", action = act)
            "forward" -> key("->", "Forward again after Back", action = act)
            "fold" -> key("Fld", "Fold or unfold block", action = act)
            "foldall" -> key("Fld-", "Fold all blocks", action = act)
            "unfoldall" -> key("Fld+", "Unfold all blocks", action = act)
            "delline" -> key(Icon.DELETE_LINE, "Delete line", action = act)
            "match" -> key(Icon.MATCH, "Jump to matching tag or bracket", action = act)
            "expand" -> key(Icon.EXPAND, "Expand selection", action = act)
            "wrap" -> key(Icon.WRAP_TAG, "Wrap in tag", action = act)
            "guides" -> key("Ind", "Show or hide indent guides", action = act)
            "ruler" -> key("Rul", "Show or hide the ruler", action = act)
            "tools" -> key("Txt", "Text tools", action = act)
            "snip" -> key("Snip", "Snippets", action = act)
            "complete" -> key("Cmp", "Suggest words", action = act)
            "mnext" -> key("+Nx", "Add a cursor at the next place with the same text", action = act)
            "mall" -> key("+All", "Put a cursor at every place with the same text", action = act)
            "preview" -> key("Prv", "Preview Markdown or HTML", action = act)
            "run" -> key("Run", "Run the file or project", action = act)
            "readonly" -> key("R/O", "Toggle read-only", action = act)
            "diff" -> key("Diff", "Compare with saved file", action = act)
            else -> TextTool.fromKey(id)?.let { tool -> key(tool.keyLabel, tool.label, action = act) }
        }
    }

    /** What the built-in key [id] does, shared by the key and the command palette. */
    private fun keyAction(id: String): (() -> Unit)? = when (id) {
        "tab" -> { { editor.tab(outdent = mods[SHIFT] != 0) } }
        "find" -> { { actions.openFind() } }
        "undo" -> { { editor.undo() } }
        "redo" -> { { editor.redo() } }
        "up" -> { { arrow(UP) } }
        "down" -> { { arrow(DOWN) } }
        "left" -> { { arrow(LEFT) } }
        "right" -> { { arrow(RIGHT) } }
        "save" -> { { actions.save() } }
        "esc" -> { { escape() } }
        "movedown" -> { { EditOps.moveLines(editor, up = false) } }
        "moveup" -> { { EditOps.moveLines(editor, up = true) } }
        "copydown" -> { { EditOps.duplicateLines(editor) } }
        "comment" -> { { toggleComment() } }
        "goto" -> { { goToLine() } }
        "symbol" -> { { goToSymbol() } }
        "bookmark" -> { { toggleBookmark() } }
        "nextmark" -> { { gotoBookmark(next = true) } }
        "prevmark" -> { { gotoBookmark(next = false) } }
        "back" -> { { jumpBack(forward = false) } }
        "forward" -> { { jumpBack(forward = true) } }
        "fold" -> { { toggleFold() } }
        "foldall" -> { { foldAll() } }
        "unfoldall" -> { { unfoldAll() } }
        "delline" -> { { EditOps.deleteLines(editor) } }
        "match" -> { { jumpToMatch() } }
        "expand" -> { { expandSelection() } }
        "wrap" -> { { wrapOrRemoveTag() } }
        "guides" -> { { actions.toggleIndentGuides() } }
        "ruler" -> { { actions.toggleRuler() } }
        "tools" -> { { textToolsMenu() } }
        "snip" -> { { snippetsMenu() } }
        "complete" -> { { editor.showCompletion() } }
        "mnext" -> { { multiMessage(editor.multi.addNext()) } }
        "mall" -> { { multiMessage(editor.multi.addAll()) } }
        "preview" -> { { actions.previewFile() } }
        "run" -> { { actions.runFile() } }
        "readonly" -> { { actions.toggleReadOnly() } }
        "diff" -> { { actions.compareWithSaved() } }
        else -> TextTool.fromKey(id)?.let { tool -> { textTool(tool) } }
    }

    /** The editor's actions for the command palette: every built-in key that is a command, and the shortcuts with no key. */
    fun commands(): List<Command> = KeyLayout.BUILTIN
        .filter { it.first !in KeyCommands.NOT_COMMANDS }
        .mapNotNull { (id, title) ->
            keyAction(id)?.let { Command("editor.$id", title, KeyCommands.SHORTCUTS[id], needsEditor = true, run = it) }
        } +
        KeyCommands.EXTRA.map { e ->
            Command("editor.${e.id}", e.title, e.label, needsEditor = true) { shortcut(e.key, ctrl = true, alt = false, shift = e.shift) }
        }

    /**
     * One key. It is an ordinary clickable view, so dragging across keys scrolls the row instead of pressing them.
     * Keys marked [repeat] start repeating after a short hold. One-shot modifiers are used up by the key they apply to.
     */
    private fun key(
        label: CharSequence,
        description: String,
        repeat: Boolean = false,
        releases: Boolean = true,
        rest: () -> Int = { colorBar },
        action: () -> Unit,
    ): KeyView {
        val v = KeyView(activity)
        v.text = label
        v.gravity = Gravity.CENTER
        v.textSize = tweaks[Tweaks.KEY_TEXT].toFloat()
        v.setTextColor(colorText)
        v.background = AppTheme.pressable(activity, rest(), palette.ripple, corner(), palette.outline)
        v.contentDescription = description
        var fired = false
        v.setOnClickListener {
            // The click that ends a hold has already been acted on by the repeats.
            if (!fired) {
                tapHaptic(v)
                action()
                if (releases) releaseOneShot()
            }
            fired = false
        }
        if (repeat) repeatWhileHeld(v, action) { held ->
            fired = held
            if (held && releases) releaseOneShot()
        }
        return v
    }

    /**
     * Runs [action] again and again while [v] is held. [onEnd] is told, when the finger leaves, whether a click that
     * follows belongs to a hold that already acted.
     */
    private fun repeatWhileHeld(v: View, action: () -> Unit, onEnd: (Boolean) -> Unit) {
        var fired = false
        val repeater = object : Runnable {
            override fun run() {
                if (!fired) tapHaptic(v)
                fired = true
                action()
                ui.postDelayed(this, tweaks[Tweaks.REPEAT_EVERY].toLong())
            }
        }
        v.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    fired = false
                    ui.postDelayed(repeater, tweaks[Tweaks.REPEAT_DELAY].toLong())
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    ui.removeCallbacks(repeater)
                    onEnd(fired)
                    // No click follows a cancel, or a finger lifted after it slid off the key.
                    if (ev.actionMasked == MotionEvent.ACTION_CANCEL || !v.isPressed) onEnd(false)
                }
            }
            false
        }
    }

    private fun tapHaptic(v: View) {
        val on = when (tweaks[Tweaks.KEY_HAPTIC]) {
            Tweaks.HAPTIC_AS_TERMINAL -> terminal.haptic
            else -> tweaks[Tweaks.KEY_HAPTIC] == Tweaks.HAPTIC_ON
        }
        if (on) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    /** A key shown as a drawn icon (see Icons.kt) rather than as text. */
    private fun key(icon: Icon, description: String, repeat: Boolean = false, action: () -> Unit): KeyView =
        key("", description, repeat = repeat, action = action).also { it.setIcon(icon, colorText) }

    private fun modKey(i: Int, name: String): TextView {
        val v = key(name, name, releases = false, rest = { modBackground(i) }) {
            mods[i] = when (tweaks[Tweaks.MODIFIERS]) {
                Tweaks.MODIFIERS_TWO -> if (mods[i] == 0) 1 else 0
                // Holding is handled by the touch; a click without one (a screen reader) locks and unlocks.
                Tweaks.MODIFIERS_HOLD -> if (mods[i] == 0) 2 else 0
                else -> (mods[i] + 1) % 3
            }
            paintMods()
        }
        if (tweaks[Tweaks.MODIFIERS] == Tweaks.MODIFIERS_HOLD) holdModifier(v, i)
        modViews[i].add(v)
        return v
    }

    /** The modifier is on for as long as the finger is on its key. */
    private fun holdModifier(v: View, i: Int) {
        v.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // Keeps the row from scrolling the hold away.
                    v.parent.requestDisallowInterceptTouchEvent(true)
                    tapHaptic(v)
                    mods[i] = 2
                    paintMods()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mods[i] = 0
                    paintMods()
                }
            }
            true
        }
    }

    private fun modBackground(i: Int): Int = when (mods[i]) {
        0 -> colorBar
        1 -> colorKey
        else -> colorAccent
    }

    private fun paintMods() {
        for (i in 0..2) {
            for (v in modViews[i]) {
                // A bar under the name, and the words read out, tell the states apart without color.
                (v as? KeyView)?.locked = mods[i] == 2
                v.contentDescription = v.text.toString() + when (mods[i]) {
                    0 -> ""
                    1 -> ", on for the next key"
                    else -> ", locked"
                }
                v.background = AppTheme.pressable(activity, modBackground(i), palette.ripple, corner(), palette.outline)
                v.setTextColor(
                    when (mods[i]) {
                        0 -> colorText
                        1 -> colorAccent
                        else -> colorLockedText
                    }
                )
            }
        }
    }

    private fun releaseOneShot() {
        for (i in 0..2) if (mods[i] == 1) mods[i] = 0
        paintMods()
    }

    /** Dims undo and redo while there is nothing to undo or redo. */
    fun refreshStates() {
        for (v in undoKeys) v.alpha = if (editor.canUndo) 1f else 0.35f
        for (v in redoKeys) v.alpha = if (editor.canRedo) 1f else 0.35f
    }

    // ------------------------------------------------------------------- actions

    private fun insertText(s: String) = editor.insertTyped(s)

    /** Says why a cursor was not added, when that is what [message] is. */
    private fun multiMessage(message: String?) {
        if (message != null) toast(message)
    }

    private fun escape() {
        editor.endSnippet()
        if (editor.multi.active) {
            editor.multi.clear()
        } else if (!actions.closeFind()) {
            val e = editor.selectionEnd
            if (editor.selectionStart != e) editor.setSelection(e)
        }
        mods.fill(0)
        paintMods()
    }

    private fun moveTo(offset: Int, extend: Boolean) {
        val t = editor.text
        val o = offset.coerceIn(0, t.length)
        if (extend) Selection.extendSelection(t, o) else Selection.setSelection(t, o)
    }

    /**
     * Arrow keys. SHFT extends the selection. CTRL jumps by word (left/right) or to the start/end of the text (up/down).
     * ALT jumps to the start/end of the line (left/right); on an indented line the start key stops at the first character first.
     */
    private fun arrow(dir: Int) {
        val t = editor.text
        val shift = mods[SHIFT] != 0
        val ctrl = mods[CTRL] != 0
        val alt = mods[ALT] != 0
        val anchor = editor.selectionStart
        val ext = editor.selectionEnd
        if (editor.multi.active) {
            // Left and right move every cursor; anything else leaves the extra cursors behind.
            if (!shift && dir == LEFT) { editor.multi.left(word = ctrl, home = alt); return }
            if (!shift && dir == RIGHT) { editor.multi.right(word = ctrl, end = alt); return }
            editor.multi.clear()
        }
        when (dir) {
            LEFT -> moveTo(
                editor.adjustHorizontalTarget(
                    ext,
                    when {
                        alt -> EditOps.smartHome(t, ext)
                        ctrl -> EditOps.wordLeft(t, ext)
                        !shift && anchor != ext -> minOf(anchor, ext)
                        else -> EditOps.prevIndex(t, ext)
                    },
                ),
                shift
            )
            RIGHT -> moveTo(
                editor.adjustHorizontalTarget(
                    ext,
                    when {
                        alt -> EditOps.lineEnd(t, ext)
                        ctrl -> EditOps.wordRight(t, ext)
                        !shift && anchor != ext -> maxOf(anchor, ext)
                        else -> EditOps.nextIndex(t, ext)
                    },
                ),
                shift
            )
            UP -> if (ctrl) {
                moveTo(0, shift)
            } else if (!editor.moveVertically(-1, shift)) {
                val layout = editor.layout ?: return
                if (shift) Selection.extendUp(t, layout) else Selection.moveUp(t, layout)
            }
            else -> if (ctrl) {
                moveTo(t.length, shift)
            } else if (!editor.moveVertically(1, shift)) {
                val layout = editor.layout ?: return
                if (shift) Selection.extendDown(t, layout) else Selection.moveDown(t, layout)
            }
        }
        editor.bringPointIntoView(editor.selectionEnd)
    }

    private fun toggleComment() {
        val syntax = actions.commentSyntax()
        if (syntax == null) {
            toast("This file type has no comment style")
            return
        }
        EditOps.toggleComment(editor, syntax.first, syntax.second)
    }

    /** Moves to the partner of the tag or bracket at the cursor. With SHFT lit the selection is stretched to there. */
    private fun jumpToMatch() {
        if (!editor.jumpToMatch(extend = mods[SHIFT] != 0)) toast("No matching tag or bracket here")
    }

    /** Grows the selection by one step. With SHFT lit it goes back through the steps instead. */
    private fun expandSelection(shrink: Boolean = mods[SHIFT] != 0) {
        if (!editor.expandSelection(shrink)) {
            toast(if (shrink) "No earlier selection to go back to" else "Everything is selected")
        }
    }

    /** Asks for a tag to wrap the selection in. With SHFT lit it removes the tag pair around the cursor instead. */
    private fun wrapOrRemoveTag(remove: Boolean = mods[SHIFT] != 0) {
        if (editor.lang.family != Family.MARKUP) {
            toast("Tags can only be used in HTML, XML and SVG files")
            return
        }
        if (remove) {
            if (!editor.removeSurroundingTag()) toast("No tag pair around the cursor")
            return
        }
        val input = EditText(activity).apply {
            hint = "div class=\"note\""
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        val box = LinearLayout(activity).apply {
            setPadding(dp(24), dp(12), dp(24), 0)
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        fun apply() {
            val typed = input.text.toString()
            if (typed.isBlank()) return
            val tag = TagWrap.tag(typed, editor.lang)
            if (tag == null) toast("That is not a tag that can hold text") else editor.wrapInTag(tag)
        }
        val dialog = AppTheme.dialogBuilder(activity)
            .setTitle("Wrap in tag")
            .setView(box)
            .setPositiveButton("Wrap") { _, _ -> apply() }
            .setNegativeButton("Cancel", null)
            .create()
        input.setOnEditorActionListener { _, _, event ->
            // A hardware Enter arrives twice, when it goes down and when it comes up; act once.
            if (event == null || event.action == KeyEvent.ACTION_DOWN) {
                dialog.dismiss()
                apply()
            }
            true
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        AppTheme.styleDialog(dialog, activity)
        input.requestFocus()
    }

    /** The list of the text tools (Ctrl+P). */
    private fun snippetsMenu() {
        if (!settings.snippets) {
            toast("Snippets are turned off in Settings > Tools > Code editor > Snippets")
            return
        }
        SnippetRunner.menu(activity, editor)
    }

    private fun textToolsMenu() {
        if (textToolsOff()) return
        TextToolRunner.menu(activity, editor, settings.textToolOptions())
    }

    /** One text tool, from its own key or shortcut. */
    private fun textTool(tool: TextTool) {
        if (textToolsOff()) return
        TextToolRunner.run(activity, editor, tool, settings.textToolOptions())
    }

    private fun textToolsOff(): Boolean {
        if (settings.textTools) return false
        toast("Text tools are off in Settings > Tools > Code editor > Text tools")
        return true
    }

    /** Marks the cursor's line, or takes its mark away (Ctrl+B). */
    private fun toggleBookmark() {
        when (editor.toggleBookmark()) {
            null -> toast("Bookmarks are off in Settings > Tools > Code editor > Navigation")
            true -> toast("Bookmark added")
            false -> toast("Bookmark removed")
        }
    }

    /** Goes to the next or previous bookmarked line (Ctrl+N and Ctrl+Shift+N). */
    private fun gotoBookmark(next: Boolean) {
        if (!editor.gotoBookmark(next)) {
            toast(if (editor.bookmarksOn) "There are no bookmarks in this file" else "Bookmarks are off in Settings > Tools > Code editor > Navigation")
        }
    }

    /** Goes back to where the cursor jumped from, or forward again (Ctrl+- and Ctrl+Shift+-). */
    private fun jumpBack(forward: Boolean) {
        if (!editor.jumpBack(forward)) {
            toast(
                if (!editor.jumpHistoryOn) "Back and forward are off in Settings > Tools > Code editor > Navigation"
                else if (forward) "There is nowhere to go forward to" else "There is nowhere to go back to",
            )
        }
    }

    private fun foldUnavailableMessage(): String? = when {
        !editor.codeFolding -> "Code folding is off in Settings > Tools > Code editor > Navigation"
        editor.longLines -> "Code folding is off for files with very long lines"
        else -> null
    }

    private fun toggleFold() {
        foldUnavailableMessage()?.let { toast(it); return }
        if (!editor.toggleFoldAtCursor()) toast("No foldable block here")
    }

    private fun foldCursor() {
        foldUnavailableMessage()?.let { toast(it); return }
        if (!editor.foldAtCursor()) toast("Nothing to fold here")
    }

    private fun unfoldCursor() {
        foldUnavailableMessage()?.let { toast(it); return }
        if (!editor.unfoldAtCursor()) toast("This line is not folded")
    }

    private fun foldAll() {
        foldUnavailableMessage()?.let { toast(it); return }
        if (editor.foldAll() == 0 && editor.navigation.folds.count == 0) toast("No foldable blocks")
    }

    private fun unfoldAll() {
        if (editor.unfoldAll() == 0) toast("Nothing is folded")
    }

    /** Lists the functions, classes and headings of the open file and goes to the one that is picked (Ctrl+O). */
    private fun goToSymbol() {
        if (editor.lang.family == Family.PLAIN) {
            toast("There are no symbols to list in a plain text file")
            return
        }
        SymbolDialog.show(activity, editor, editor.lang)
    }

    private fun goToLine() {
        val total = editor.text.count { it == '\n' } + 1
        val input = EditText(activity).apply {
            hint = "1 to $total"
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine()
        }
        val box = LinearLayout(activity).apply {
            setPadding(dp(24), dp(12), dp(24), 0)
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val dialog = AppTheme.dialogBuilder(activity)
            .setTitle("Go to line")
            .setView(box)
            .setPositiveButton("Go") { _, _ ->
                val n = (input.text.toString().toIntOrNull() ?: 1).coerceIn(1, total)
                val t = editor.text
                var offset = 0
                var line = 1
                while (line < n && offset < t.length) {
                    if (t[offset] == '\n') line++
                    offset++
                }
                editor.jumpTo(offset)
            }
            .setNegativeButton("Cancel", null)
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        AppTheme.styleDialog(dialog, activity)
        input.requestFocus()
    }

    /** Shortcuts, shared by the on-screen CTRL key and a hardware keyboard. */
    fun shortcut(ch: Char, ctrl: Boolean, alt: Boolean, shift: Boolean): Boolean {
        if (!ctrl || alt) return false
        when (ch) {
            's' -> actions.save()
            'f', 'h' -> actions.openFind(replace = ch == 'h')
            'z' -> if (shift) editor.redo() else editor.undo()
            'y' -> if (shift) actions.previewFile() else editor.redo()
            'a' -> editor.selectAll()
            'c' -> editor.onTextContextMenuItem(android.R.id.copy)
            'x' -> editor.onTextContextMenuItem(android.R.id.cut)
            'v' -> editor.onTextContextMenuItem(android.R.id.paste)
            'd' -> if (shift) multiMessage(editor.multi.addNext()) else EditOps.duplicateLines(editor)
            'k' -> EditOps.deleteLines(editor)
            'l' -> if (shift) multiMessage(editor.multi.addAll()) else EditOps.selectLines(editor)
            'j' -> if (shift) textTool(TextTool.FORMAT_JSON) else EditOps.joinLines(editor)
            '\n' -> EditOps.insertLine(editor, above = shift)
            ']' -> if (shift) unfoldCursor() else EditOps.indent(editor, outdent = false)
            '[' -> if (shift) foldCursor() else EditOps.indent(editor, outdent = true)
            '}' -> unfoldCursor()
            '{' -> foldCursor()
            '9' -> foldAll()
            '0' -> unfoldAll()
            '/' -> toggleComment()
            'g' -> if (shift) actions.toggleIndentGuides() else goToLine()
            'q' -> actions.toggleRuler()
            'o' -> goToSymbol()
            'b' -> toggleBookmark()
            'n' -> gotoBookmark(next = !shift)
            '-' -> jumpBack(forward = shift)
            'm' -> jumpToMatch()
            'e' -> expandSelection(shift)
            't' -> wrapOrRemoveTag(shift)
            'p' -> if (shift) actions.openCommandPalette() else textToolsMenu()
            '.' -> snippetsMenu()
            ' ' -> editor.showCompletion()
            'u' -> textTool(if (shift) TextTool.LOWER else TextTool.UPPER)
            'r' -> textTool(if (shift) TextTool.SORT_DOWN else TextTool.SORT)
            'i' -> textTool(TextTool.SWAP)
            'w' -> actions.closeTab()
            '\t' -> actions.switchTab(if (shift) -1 else 1)
            else -> return false
        }
        return true
    }

    /**
     * A character typed on the soft keyboard. With CTRL or ALT armed it runs a shortcut; with only SHFT armed
     * it is typed as a capital. Returns true when the character was used up here.
     */
    fun onTypedChar(c: Char): Boolean {
        val ctrl = mods[CTRL] != 0
        val alt = mods[ALT] != 0
        val shift = mods[SHIFT] != 0
        if (!ctrl && !alt && !shift) return false
        if (ctrl || alt) {
            if (!shortcut(c.lowercaseChar(), ctrl, alt, shift)) {
                toast((if (ctrl) "Ctrl+" else "Alt+") + c.uppercaseChar() + " isn't a shortcut")
            }
        } else {
            insertText(c.uppercaseChar().toString())
        }
        releaseOneShot()
        return true
    }

    // --------------------------------------------------------------- editing the keys

    /**
     * Menu > Edit keys: the quick dialogs, for the open file's language when "keys by language" is on. The
     * fuller page is Settings > Tools > Code editor > Key Editor.
     */
    fun showEditor() {
        KeyEditor(activity, language.takeIf { settings.keysByLanguage }) { reload() }.show()
    }
}
