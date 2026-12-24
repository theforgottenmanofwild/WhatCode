package com.whatcode.settings

import android.content.Context
import com.whatcode.editor.EditorTuning

/** Reads and saves [EditorTuning] in the editor's settings file. */
class TuningSettings(context: Context) {
    private val prefs = context.getSharedPreferences("editor", Context.MODE_PRIVATE)

    fun read(): EditorTuning {
        val d = EditorTuning()
        fun whole(key: String, fallback: Int) = prefs.getInt(key, fallback).coerceIn(BOUNDS.getValue(key))
        fun names(key: String, fallback: Set<String>) = prefs.getString(key, null)?.let(::parseNames) ?: fallback
        return EditorTuning(
            mergeMs = whole(MERGE_MS, d.mergeMs),
            undoSteps = whole(UNDO_STEPS, d.undoSteps),
            undoChars = whole(UNDO_CHARS, d.undoChars),
            pairs = PAIRS.filter { prefs.getBoolean(it.value, true) }.keys.joinToString(""),
            beforePair = prefs.getString(BEFORE_PAIR, d.beforePair)?.take(MAX_TEXT) ?: d.beforePair,
            colonLanguages = names(COLON_LANGUAGES, d.colonLanguages),
            tabLanguages = names(TAB_LANGUAGES, d.tabLanguages),
            lineScan = whole(LINE_SCAN, d.lineScan),
            indentScan = whole(INDENT_SCAN, d.indentScan),
            bracketScan = whole(BRACKET_SCAN, d.bracketScan),
            matchAngles = prefs.getBoolean(MATCH_ANGLES, d.matchAngles),
            genericLanguages = names(GENERIC_LANGUAGES, d.genericLanguages),
            whitespaceAlpha = whole(WHITESPACE_ALPHA, d.whitespaceAlpha),
            markPercent = whole(MARK_PERCENT, d.markPercent),
            guideRows = whole(GUIDE_ROWS, d.guideRows),
            zoomStep = whole(ZOOM_STEP, d.zoomStep),
            findCase = prefs.getBoolean(FIND_CASE, d.findCase),
            findWord = prefs.getBoolean(FIND_WORD, d.findWord),
            findRegex = prefs.getBoolean(FIND_REGEX, d.findRegex),
            findFill = whole(FIND_FILL, d.findFill),
            findFillLines = prefs.getBoolean(FIND_FILL_LINES, d.findFillLines),
            findHighlights = whole(FIND_HIGHLIGHTS, d.findHighlights),
            findDelayMs = whole(FIND_DELAY, d.findDelayMs),
            wordsAround = whole(WORDS_AROUND, d.wordsAround),
            otherChars = whole(OTHER_CHARS, d.otherChars),
            otherFiles = whole(OTHER_FILES, d.otherFiles),
            wordLength = whole(WORD_LENGTH, d.wordLength),
            wordCount = whole(WORD_COUNT, d.wordCount),
            popupRows = whole(POPUP_ROWS, d.popupRows),
            popupText = whole(POPUP_TEXT, d.popupText),
            popupWidth = whole(POPUP_WIDTH, d.popupWidth),
            pluginShare = whole(PLUGIN_SHARE, d.pluginShare),
            pluginTriggers = prefs.getString(PLUGIN_TRIGGERS, d.pluginTriggers)?.take(MAX_TEXT) ?: d.pluginTriggers,
            hintDelayMs = whole(HINT_DELAY, d.hintDelayMs),
            notAfter = prefs.getString(NOT_AFTER, d.notAfter)?.take(MAX_TEXT) ?: d.notAfter,
        )
    }

    fun setNumber(key: String, value: Int) = prefs.edit().putInt(key, value.coerceIn(BOUNDS.getValue(key))).apply()

    fun setFlag(key: String, value: Boolean) = prefs.edit().putBoolean(key, value).apply()

    fun setText(key: String, value: String) = prefs.edit().putString(key, value.take(MAX_TEXT)).apply()

    fun reset() {
        val edit = prefs.edit()
        for (key in KEYS) edit.remove(key)
        edit.apply()
    }

    companion object {
        const val MERGE_MS = "tune_merge_ms"
        const val UNDO_STEPS = "tune_undo_steps"
        const val UNDO_CHARS = "tune_undo_chars"
        const val BEFORE_PAIR = "tune_before_pair"
        const val COLON_LANGUAGES = "tune_colon_languages"
        const val TAB_LANGUAGES = "tune_tab_languages"
        const val LINE_SCAN = "tune_line_scan"
        const val INDENT_SCAN = "tune_indent_scan"
        const val BRACKET_SCAN = "tune_bracket_scan"
        const val MATCH_ANGLES = "tune_match_angles"
        const val GENERIC_LANGUAGES = "tune_generic_languages"
        const val WHITESPACE_ALPHA = "tune_whitespace_alpha"
        const val MARK_PERCENT = "tune_mark_percent"
        const val GUIDE_ROWS = "tune_guide_rows"
        const val ZOOM_STEP = "tune_zoom_step"
        const val FIND_CASE = "tune_find_case"
        const val FIND_WORD = "tune_find_word"
        const val FIND_REGEX = "tune_find_regex"
        const val FIND_FILL = "tune_find_fill"
        const val FIND_FILL_LINES = "tune_find_fill_lines"
        const val FIND_HIGHLIGHTS = "tune_find_highlights"
        const val FIND_DELAY = "tune_find_delay"
        const val WORDS_AROUND = "tune_words_around"
        const val OTHER_CHARS = "tune_other_chars"
        const val OTHER_FILES = "tune_other_files"
        const val WORD_LENGTH = "tune_word_length"
        const val WORD_COUNT = "tune_word_count"
        const val POPUP_ROWS = "tune_popup_rows"
        const val POPUP_TEXT = "tune_popup_text"
        const val POPUP_WIDTH = "tune_popup_width"
        const val PLUGIN_SHARE = "tune_plugin_share"
        const val PLUGIN_TRIGGERS = "tune_plugin_triggers"
        const val HINT_DELAY = "tune_hint_delay"
        const val NOT_AFTER = "tune_not_after"
        const val MAX_TEXT = 300

        /** The saved switch of each pair, by its opening character. */
        val PAIRS = linkedMapOf(
            '(' to "tune_pair_round", '[' to "tune_pair_square", '{' to "tune_pair_curly",
            '"' to "tune_pair_double", '\'' to "tune_pair_single", '`' to "tune_pair_backtick",
        )

        val BOUNDS: Map<String, IntRange> = mapOf(
            MERGE_MS to 0..10_000,
            UNDO_STEPS to 10..10_000,
            UNDO_CHARS to 100_000..32_000_000,
            LINE_SCAN to 100..100_000,
            INDENT_SCAN to 1_000..2_000_000,
            BRACKET_SCAN to 100..200_000,
            WHITESPACE_ALPHA to 30..255,
            MARK_PERCENT to 50..300,
            GUIDE_ROWS to 10..5_000,
            ZOOM_STEP to 5..200,
            FIND_FILL to 0..1_000,
            FIND_HIGHLIGHTS to 100..20_000,
            FIND_DELAY to 0..3_000,
            WORDS_AROUND to 1_000..1_000_000,
            OTHER_CHARS to 0..2_000_000,
            OTHER_FILES to 0..50,
            WORD_LENGTH to 8..256,
            WORD_COUNT to 1..50,
            POPUP_ROWS to 2..12,
            POPUP_TEXT to 10..24,
            POPUP_WIDTH to 100..300,
            PLUGIN_SHARE to 0..100,
            HINT_DELAY to 0..2_000,
        )

        val TEXT_KEYS = listOf(BEFORE_PAIR, COLON_LANGUAGES, TAB_LANGUAGES, GENERIC_LANGUAGES, PLUGIN_TRIGGERS, NOT_AFTER)
        val FLAG_KEYS = PAIRS.values + listOf(MATCH_ANGLES, FIND_CASE, FIND_WORD, FIND_REGEX, FIND_FILL_LINES)
        val KEYS = BOUNDS.keys + TEXT_KEYS + FLAG_KEYS

        /** The names in a list separated by commas. */
        fun parseNames(text: String): Set<String> =
            text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }
}
