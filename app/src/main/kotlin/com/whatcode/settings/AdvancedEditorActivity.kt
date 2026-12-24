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

        defaultsSection(
            "Put every choice on this page back to its default?",
            "Editor advanced returned to default"
        ) { settings.reset() }
    }

    private fun number(label: String, key: String, value: Int, presets: List<Int>, show: (Int) -> String) {
        val range = TuningSettings.BOUNDS.getValue(key)
        numberRow(label, value, presets, range.first, range.last, show) { settings.setNumber(key, it) }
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
