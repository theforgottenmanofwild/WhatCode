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
) {
    companion object {
        const val ALL_PAIRS = "([{\"'`"

        /** What the editor uses now; the editor screen sets it from the saved settings. */
        @Volatile
        var current = EditorTuning()
    }
}
