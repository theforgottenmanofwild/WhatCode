package com.whatcode.settings

import android.app.AlertDialog
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage

/** Settings > Tools > Code editor > Editor advanced: limits and lists that rarely need a change. */
class AdvancedEditorActivity : SettingsPage("Editor advanced") {

    private val settings by lazy { TuningSettings(this) }

    override fun render() {
        content.removeAllViews()
        val now = settings.read()

        content.addView(sectionTitle("UNDO"))
        number("Join edits made within", TuningSettings.MERGE_MS, now.mergeMs, listOf(0, 500, 1000, 2000)) { "$it ms" }
        number("Undo steps of an ordinary file", TuningSettings.UNDO_STEPS, now.undoSteps, listOf(200, 1000, 5000)) { "%,d".format(it) }
        number("Undo memory", TuningSettings.UNDO_CHARS, now.undoChars, listOf(1_000_000, 4_000_000, 16_000_000)) { "%,d characters".format(it) }

        content.addView(sectionTitle("PAIRS CLOSED AS YOU TYPE"))
        content.addView(muted("These apply while Close brackets and quotes is on, on the Typing page."))
        pair("Close ( )", '(', now.pairs)
        pair("Close [ ]", '[', now.pairs)
        pair("Close { }", '{', now.pairs)
        pair("Close double quotes", '"', now.pairs)
        pair("Close single quotes", '\'', now.pairs)
        pair("Close backticks", '`', now.pairs)
        textRow("Open a bracket pair before", TuningSettings.BEFORE_PAIR, now.beforePair,
            "A pair also opens before a space or the end of the file.")

        content.addView(sectionTitle("INDENTATION"))
        textRow("Languages that indent after a colon", TuningSettings.COLON_LANGUAGES, now.colonLanguages.joinToString(", "),
            "Language names as the status bar shows them, separated by commas.")
        textRow("Languages indented with tabs", TuningSettings.TAB_LANGUAGES, now.tabLanguages.joinToString(", "),
            "Used for a file that shows no pattern of its own, with Indentation set to Automatic.")
        number("Quote search length", TuningSettings.LINE_SCAN, now.lineScan, listOf(1000, 5000, 20_000)) { "%,d characters".format(it) }
        number("Indentation search length", TuningSettings.INDENT_SCAN, now.indentScan, listOf(50_000, 200_000, 1_000_000)) { "%,d characters".format(it) }

        content.addView(sectionTitle("BRACKET MATCHING"))
        number("Bracket search distance", TuningSettings.BRACKET_SCAN, now.bracketScan, listOf(2000, 10_000, 50_000)) { "%,d characters".format(it) }
        content.addView(toggle("Match angle brackets", now.matchAngles) {
            settings.setFlag(TuningSettings.MATCH_ANGLES, it)
            render()
        })
        textRow("Languages with generics", TuningSettings.GENERIC_LANGUAGES, now.genericLanguages.joinToString(", "),
            "Where < and > are matched as generics. HTML, XML and SVG match them as tags.")

        content.addView(sectionTitle("DRAWING AND ZOOM"))
        number("Whitespace mark strength", TuningSettings.WHITESPACE_ALPHA, now.whitespaceAlpha, listOf(70, 130, 200, 255)) { "$it of 255" }
        number("Whitespace mark size", TuningSettings.MARK_PERCENT, now.markPercent, listOf(75, 100, 150, 200)) { "$it%" }
        number("Indent guide search", TuningSettings.GUIDE_ROWS, now.guideRows, listOf(50, 200, 1000)) { "$it rows" }
        number("Pinch zoom step", TuningSettings.ZOOM_STEP, now.zoomStep, listOf(10, 25, 50, 100)) { "${it / 100f} sp" }

        content.addView(sectionTitle("FIND AND REPLACE"))
        flag("Find: case sensitive", TuningSettings.FIND_CASE, now.findCase)
        flag("Find: whole word", TuningSettings.FIND_WORD, now.findWord)
        flag("Find: regular expression", TuningSettings.FIND_REGEX, now.findRegex)
        number("Longest selection Find starts with", TuningSettings.FIND_FILL, now.findFill, listOf(0, 100, 500)) { "%,d characters".format(it) }
        flag("Start Find with several lines", TuningSettings.FIND_FILL_LINES, now.findFillLines)
        number("Matches highlighted", TuningSettings.FIND_HIGHLIGHTS, now.findHighlights, listOf(1000, 3000, 10_000)) { "%,d".format(it) }
        number("Search again in a long file after", TuningSettings.FIND_DELAY, now.findDelayMs, listOf(100, 300, 1000)) { "$it ms" }

        content.addView(sectionTitle("WORD SUGGESTIONS"))
        number("Words read around the cursor", TuningSettings.WORDS_AROUND, now.wordsAround, listOf(20_000, 100_000, 500_000)) { "%,d characters".format(it) }
        number("Read from each other tab", TuningSettings.OTHER_CHARS, now.otherChars, listOf(50_000, 300_000, 1_000_000)) { "%,d characters".format(it) }
        number("Other tabs read", TuningSettings.OTHER_FILES, now.otherFiles, listOf(3, 10, 25)) { "$it" }
        number("Longest word suggested", TuningSettings.WORD_LENGTH, now.wordLength, listOf(32, 64, 128)) { "$it characters" }
        number("Most word suggestions", TuningSettings.WORD_COUNT, now.wordCount, listOf(4, 8, 16)) { "$it" }
        number("Rows without a language server", TuningSettings.POPUP_ROWS, now.popupRows, listOf(4, 6, 8)) { "$it" }
        number("Suggestion text size", TuningSettings.POPUP_TEXT, now.popupText, listOf(13, 15, 18)) { "$it sp" }
        number("Narrowest suggestion row", TuningSettings.POPUP_WIDTH, now.popupWidth, listOf(120, 150, 220)) { "$it dp" }
        number("List kept for plugins", TuningSettings.PLUGIN_SHARE, now.pluginShare, listOf(0, 25, 50)) { "$it%" }
        textRow("Characters that ask plugins", TuningSettings.PLUGIN_TRIGGERS, now.pluginTriggers,
            "Typing one of these brings up plugin suggestions at once.")

        content.addView(sectionTitle("SNIPPETS"))
        number("Abbreviation hint after", TuningSettings.HINT_DELAY, now.hintDelayMs, listOf(0, 150, 500)) { "$it ms" }
        textRow("No snippet right after", TuningSettings.NOT_AFTER, now.notAfter,
            "Tab does not expand a word that follows one of these.")

        defaultsSection(
            "Put every choice on this page back to its default?",
            "Editor advanced returned to default"
        ) { settings.reset() }
    }

    private fun number(label: String, key: String, value: Int, presets: List<Int>, show: (Int) -> String) {
        val range = TuningSettings.BOUNDS.getValue(key)
        numberRow(label, value, presets, range.first, range.last, show) { settings.setNumber(key, it) }
    }

    private fun flag(label: String, key: String, on: Boolean) {
        content.addView(toggle(label, on) {
            settings.setFlag(key, it)
            render()
        })
    }

    private fun pair(label: String, opener: Char, pairs: String) {
        content.addView(toggle(label, opener in pairs) {
            settings.setFlag(TuningSettings.PAIRS.getValue(opener), it)
            render()
        })
    }

    private fun textRow(label: String, key: String, value: String, note: String) {
        content.addView(
            wide("$label   ·   ${value.ifEmpty { "none" }}") { ask(label, key, value) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { setMargins(0, dp(4), 0, dp(4)) }
        )
        content.addView(muted(note))
    }

    private fun ask(title: String, key: String, value: String) {
        val input = EditText(this).apply {
            setText(value)
            setSingleLine()
            setSelection(text.length)
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setPositiveButton("Set") { _, _ ->
                cancelReset()
                settings.setText(key, input.text.toString().trim())
                render()
            }
            .setNegativeButton("Cancel", null)
            .create()
        dialog.show()
        AppTheme.styleDialog(dialog, this)
    }
}
