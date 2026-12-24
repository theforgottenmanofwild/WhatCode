package com.whatcode.editor

/** The numbers and lists of the editor that can be changed on Settings > Tools > Code editor > Editor advanced. */
data class EditorTuning(
    val mergeMs: Int = 1000,
    val undoSteps: Int = EditHistory.MAX_EDITS,
    val undoChars: Int = EditHistory.MAX_CHARS,
    /** The opening characters that are closed as they are typed. */
    val pairs: String = ALL_PAIRS,
    val beforePair: String = ")]}>,;:",
    val colonLanguages: Set<String> = setOf("Python", "YAML"),
    val tabLanguages: Set<String> = setOf("Go", "Go module", "Makefile"),
    val lineScan: Int = 5000,
    val indentScan: Int = 200_000,
    val bracketScan: Int = BracketMatch.MAX_SCAN,
    val matchAngles: Boolean = true,
    val genericLanguages: Set<String> = setOf("TypeScript", "Kotlin", "Java", "C#", "C++", "Rust", "Swift", "Dart", "Scala"),
    val whitespaceAlpha: Int = 130,
    val markPercent: Int = 100,
    val guideRows: Int = 200,
    /** The smallest change a pinch makes, in hundredths of an sp. */
    val zoomStep: Int = 25,
    val findCase: Boolean = false,
    val findWord: Boolean = false,
    val findRegex: Boolean = false,
    /** The longest selection that Find starts with; 0 for none. */
    val findFill: Int = 100,
    val findFillLines: Boolean = false,
    val findHighlights: Int = 3000,
    val findDelayMs: Int = 300,
    val wordsAround: Int = 100_000,
    val otherChars: Int = 300_000,
    val otherFiles: Int = 10,
    val wordLength: Int = 64,
    val wordCount: Int = 8,
    val popupRows: Int = 6,
    val popupText: Int = 15,
    val popupWidth: Int = 150,
    /** The percentage of the list kept for plugins beside a language server. */
    val pluginShare: Int = 25,
    val pluginTriggers: String = ".",
    val hintDelayMs: Int = 150,
    val notAfter: String = ".-$@#\\",
) {
    companion object {
        const val ALL_PAIRS = "([{\"'`"

        /** What the editor uses now; the editor screen sets it from the saved settings. */
        @Volatile
        var current = EditorTuning()
    }
}
