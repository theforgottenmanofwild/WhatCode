package com.whatcode.lsp

import com.whatcode.settings.ValueStore

/**
 * The choices about what the editor does with a language server's answers: information that pops up when a problem
 * or a name is tapped, how problems are drawn, quick fixes, signature help, how suggestions look and formatting on
 * save. They apply to every server, the ones on this phone and remote ones, and are saved in the same file as
 * [LspSettings] under names that begin with `ui.`. No Android here (unit tested).
 */
class LspUiSettings(private val store: ValueStore) {

    /** A choice from a short list: [key] is what is saved. */
    interface Keyed {
        val key: String
        val label: String
    }

    /** What a tap on the text brings up. */
    enum class Tap(override val key: String, override val label: String) : Keyed {
        PROBLEMS("problems", "A tap on a problem"),
        NAMES("names", "A tap on a problem, or two taps on a name"),
        EVERY("every", "A tap on a problem or on any name"),
        OFF("off", "Nothing"),
    }

    /** Which problems are underlined: those of this kind and worse. [worst] is the highest severity number that counts. */
    enum class Shown(override val key: String, override val label: String, val worst: Int) : Keyed {
        ERRORS("errors", "Errors only", Diagnostic.ERROR),
        WARNINGS("warnings", "Errors and warnings", Diagnostic.WARNING),
        INFO("info", "Errors, warnings and information", Diagnostic.INFO),
        HINTS("hints", "Everything, hints too", Diagnostic.HINT),
    }

    /** Which problems also show their words at the end of their line; [worst] is 0 for none. */
    enum class Inline(override val key: String, override val label: String, val worst: Int) : Keyed {
        OFF("off", "Off", 0),
        ERRORS("errors", "Errors", Diagnostic.ERROR),
        WARNINGS("warnings", "Errors and warnings", Diagnostic.WARNING),
        ALL("all", "Everything underlined", Diagnostic.HINT),
    }

    /** Which inlay hints are written beside the code. [allows] says whether a hint of a kind (see [InlayHints.TYPE]) is. */
    enum class InlayKinds(override val key: String, override val label: String) : Keyed {
        ALL("all", "Types and parameter names"),
        TYPES("types", "Types only"),
        PARAMETERS("parameters", "Parameter names only");

        fun allows(kind: Int): Boolean = when (this) {
            ALL -> true
            TYPES -> kind != InlayHints.PARAMETER
            PARAMETERS -> kind == InlayHints.PARAMETER
        }
    }

    /**
     * Which code lenses are written by the code. [allows] says whether a lens with a command is (see [CodeLenses.isReference]);
     * a lens the server has not filled in yet has no command to tell by, so it is let through and judged once it is.
     */
    enum class LensKinds(override val key: String, override val label: String) : Keyed {
        ALL("all", "References and commands"),
        REFERENCES("references", "References and implementations only"),
        COMMANDS("commands", "Commands only");

        fun allows(command: LspCommand?): Boolean = when {
            command == null || this == ALL -> true
            this == REFERENCES -> CodeLenses.isReference(command)
            else -> !CodeLenses.isReference(command)
        }
    }

    /** Which symbols the search of the whole project lists. [allows] says whether a symbol of a kind (see [WorkspaceSymbols.kindName]) is. */
    enum class SymbolKinds(override val key: String, override val label: String) : Keyed {
        ALL("all", "Everything"),
        DECLARATIONS("declarations", "Types and functions only");

        fun allows(kind: Int): Boolean = this == ALL || WorkspaceSymbols.isDeclaration(kind)
    }

    // ------------------------------------------------------------------ the popup

    var tap: Tap
        get() = choice(TAP, Tap.values(), Tap.NAMES)
        set(v) = store.put(TAP, v.key)

    /** How many lines of a problem show before "More". */
    var popupLines: Int
        get() = whole(POPUP_LINES, DEFAULT_POPUP_LINES, POPUP_LINES_RANGE)
        set(v) = store.put(POPUP_LINES, v.coerceIn(POPUP_LINES_RANGE))

    /** The most of the screen's height the opened popup takes, in percent. */
    var popupHeight: Int
        get() = whole(POPUP_HEIGHT, DEFAULT_POPUP_HEIGHT, POPUP_HEIGHT_RANGE)
        set(v) = store.put(POPUP_HEIGHT, v.coerceIn(POPUP_HEIGHT_RANGE))

    /** Seconds before the popup goes by itself; 0 keeps it until something else is touched. */
    var popupSeconds: Int
        get() = whole(POPUP_SECONDS, DEFAULT_POPUP_SECONDS, POPUP_SECONDS_RANGE)
        set(v) = store.put(POPUP_SECONDS, v.coerceIn(POPUP_SECONDS_RANGE))

    /** Milliseconds a mouse or stylus rests on a name before its information shows; 0 turns that off. */
    var hoverDelay: Int
        get() = whole(HOVER_DELAY, DEFAULT_HOVER_DELAY, HOVER_DELAY_RANGE)
        set(v) = store.put(HOVER_DELAY, v.coerceIn(HOVER_DELAY_RANGE))

    var markdown: Boolean
        get() = flag(MARKDOWN, true)
        set(v) = store.put(MARKDOWN, v)

    /** The buttons (quick fix, copy, definition) under the words of the popup. */
    var popupActions: Boolean
        get() = flag(POPUP_ACTIONS, true)
        set(v) = store.put(POPUP_ACTIONS, v)

    /** Open the card with the whole reason showing, instead of the first few lines and "More". */
    var popupExpanded: Boolean
        get() = flag(POPUP_EXPANDED, false)
        set(v) = store.put(POPUP_EXPANDED, v)

    // ------------------------------------------------------------------ problems

    var shown: Shown
        get() = choice(SHOWN, Shown.values(), Shown.INFO)
        set(v) = store.put(SHOWN, v.key)

    var inline: Inline
        get() = choice(INLINE, Inline.values(), Inline.ERRORS)
        set(v) = store.put(INLINE, v.key)

    /** Small marks at the right edge, as far down as the problem is in the file. */
    var edgeMarks: Boolean
        get() = flag(EDGE, true)
        set(v) = store.put(EDGE, v)

    /** The server's state and the problem count in the status bar. */
    var statusChip: Boolean
        get() = flag(CHIP, true)
        set(v) = store.put(CHIP, v)

    /** Offer to install a server (once for each language, each time the app starts) when a file is shown that has none. */
    var offerSetup: Boolean
        get() = flag(OFFER_SETUP, true)
        set(v) = store.put(OFFER_SETUP, v)

    /** When no server works for the file, say why in the status bar (not installed, switched off, no project), and what to do. */
    var chipHints: Boolean
        get() = flag(CHIP_HINTS, true)
        set(v) = store.put(CHIP_HINTS, v)

    /** A finger is wider than a letter: a tap just beside a short problem counts as a tap on it. */
    var easyTaps: Boolean
        get() = flag(EASY_TAPS, true)
        set(v) = store.put(EASY_TAPS, v)

    /** Draw a line through names that the server says are deprecated. */
    var strikeDeprecated: Boolean
        get() = flag(STRIKE_DEPRECATED, true)
        set(v) = store.put(STRIKE_DEPRECATED, v)

    /** Show code the server says is never used in faded colours. */
    var fadeUnused: Boolean
        get() = flag(FADE_UNUSED, true)
        set(v) = store.put(FADE_UNUSED, v)

    /** Mark the other places where the name at the cursor is used. */
    var highlightUses: Boolean
        get() = flag(HIGHLIGHT_USES, true)
        set(v) = store.put(HIGHLIGHT_USES, v)

    // ------------------------------------------------------------------ semantic colours

    /** Colour names by what the server says they are (a class, a parameter, a constant) over the built-in highlighting. */
    var semanticColors: Boolean
        get() = flag(SEMANTIC, true)
        set(v) = store.put(SEMANTIC, v)

    /** Files longer than this many characters get no semantic colours; asking about all of a big file costs time and battery. */
    var semanticMax: Int
        get() = whole(SEMANTIC_MAX, DEFAULT_SEMANTIC_MAX, SEMANTIC_MAX_RANGE)
        set(v) = store.put(SEMANTIC_MAX, v.coerceIn(SEMANTIC_MAX_RANGE))

    // ------------------------------------------------------------------ inlay hints

    /** Write the types and parameter names a server knows faintly at the end of the line they belong to. */
    var inlayHints: Boolean
        get() = flag(INLAY, true)
        set(v) = store.put(INLAY, v)

    var inlayKinds: InlayKinds
        get() = choice(INLAY_KINDS, InlayKinds.values(), InlayKinds.ALL)
        set(v) = store.put(INLAY_KINDS, v.key)

    /** Files longer than this many characters get no hints; a file longer than [InlayHints.WHOLE_BELOW] is asked about a screenful at a time. */
    var inlayMax: Int
        get() = whole(INLAY_MAX, DEFAULT_INLAY_MAX, INLAY_MAX_RANGE)
        set(v) = store.put(INLAY_MAX, v.coerceIn(INLAY_MAX_RANGE))

    /** Leave the hints off the line the cursor is on while text is typed there, so they do not move under the typing. */
    var inlayHideTyping: Boolean
        get() = flag(INLAY_HIDE_TYPING, true)
        set(v) = store.put(INLAY_HIDE_TYPING, v)

    // ------------------------------------------------------------------ code lens

    /** Write the small lines a server has for a place, such as `3 references` or `Run test`, at the end of that place's line. */
    var codeLens: Boolean
        get() = flag(LENS, true)
        set(v) = store.put(LENS, v)

    var lensKinds: LensKinds
        get() = choice(LENS_KINDS, LensKinds.values(), LensKinds.ALL)
        set(v) = store.put(LENS_KINDS, v.key)

    /** Files longer than this many characters get no code lens. */
    var lensMax: Int
        get() = whole(LENS_MAX, DEFAULT_LENS_MAX, LENS_MAX_RANGE)
        set(v) = store.put(LENS_MAX, v.coerceIn(LENS_MAX_RANGE))

    // ------------------------------------------------------------------ symbols in the project

    var symbolKinds: SymbolKinds
        get() = choice(SYMBOL_KINDS, SymbolKinds.values(), SymbolKinds.ALL)
        set(v) = store.put(SYMBOL_KINDS, v.key)

    /** The most symbols the search of the whole project lists; the best fits are kept. */
    var symbolMax: Int
        get() = whole(SYMBOL_MAX, DEFAULT_SYMBOL_MAX, SYMBOL_MAX_RANGE)
        set(v) = store.put(SYMBOL_MAX, v.coerceIn(SYMBOL_MAX_RANGE))

    // ------------------------------------------------------------------ call and type hierarchy

    /** Offer the call hierarchy and the type hierarchy in the more actions, for the servers that can give them. */
    var hierarchy: Boolean
        get() = flag(HIERARCHY, true)
        set(v) = store.put(HIERARCHY, v)

    /** How many levels below the first entry a hierarchy may be opened; an entry that far down is shown but not opened. */
    var hierarchyDepth: Int
        get() = whole(HIERARCHY_DEPTH, Hierarchies.DEFAULT_DEPTH, HIERARCHY_DEPTH_RANGE)
        set(v) = store.put(HIERARCHY_DEPTH, v.coerceIn(HIERARCHY_DEPTH_RANGE))

    /** The most entries listed below one entry; the rest are counted in a line under them. */
    var hierarchyMax: Int
        get() = whole(HIERARCHY_MAX, Hierarchies.DEFAULT_MAX, HIERARCHY_MAX_RANGE)
        set(v) = store.put(HIERARCHY_MAX, v.coerceIn(HIERARCHY_MAX_RANGE))

    // ------------------------------------------------------------------ expand selection

    /** Let the language servers add their own steps to the "expand selection" key (an expression, a statement, a block). */
    var selectionRanges: Boolean
        get() = flag(SELECTION_RANGES, true)
        set(v) = store.put(SELECTION_RANGES, v)

    // ------------------------------------------------------------------ folding

    /** Let the language servers say which blocks can be folded, beside the blocks the editor finds itself. */
    var foldingRanges: Boolean
        get() = flag(FOLDING_RANGES, true)
        set(v) = store.put(FOLDING_RANGES, v)

    // ------------------------------------------------------------------ breadcrumbs

    /** Let the language servers say what holds the cursor (the class and the function), for the status bar and its list. */
    var breadcrumbs: Boolean
        get() = flag(BREADCRUMBS, true)
        set(v) = store.put(BREADCRUMBS, v)

    // ------------------------------------------------------------------ links

    /** Let the language servers find links in the text (a path in an `import`, a `src` or `href`), opened from a card when one is tapped. */
    var documentLinks: Boolean
        get() = flag(DOCUMENT_LINKS, true)
        set(v) = store.put(DOCUMENT_LINKS, v)

    /** Underline the links a server found, faintly, so that it can be seen which text can be tapped. */
    var linksMarked: Boolean
        get() = flag(LINKS_MARKED, true)
        set(v) = store.put(LINKS_MARKED, v)

    // ------------------------------------------------------------------ quick fixes

    /** Ask for fixes when a problem is tapped, so the popup can offer them at once. */
    var fixesInPopup: Boolean
        get() = flag(FIXES, true)
        set(v) = store.put(FIXES, v)

    // ------------------------------------------------------------------ signature help

    var signature: Boolean
        get() = flag(SIGNATURE, true)
        set(v) = store.put(SIGNATURE, v)

    /** Keep the signature up to date while the arguments are typed (a comma moves to the next parameter). */
    var signatureFollows: Boolean
        get() = flag(SIGNATURE_FOLLOWS, true)
        set(v) = store.put(SIGNATURE_FOLLOWS, v)

    // ------------------------------------------------------------------ suggestions

    var completionDetails: Boolean
        get() = flag(COMPLETION_DETAILS, true)
        set(v) = store.put(COMPLETION_DETAILS, v)

    var completionKinds: Boolean
        get() = flag(COMPLETION_KINDS, true)
        set(v) = store.put(COMPLETION_KINDS, v)

    /** Make the other changes a suggestion asks for, such as adding its import line. */
    var completionImports: Boolean
        get() = flag(COMPLETION_IMPORTS, true)
        set(v) = store.put(COMPLETION_IMPORTS, v)

    /** Also offer names that contain the typed letters in order, not only those that begin with them. */
    var completionFuzzy: Boolean
        get() = flag(COMPLETION_FUZZY, true)
        set(v) = store.put(COMPLETION_FUZZY, v)

    /** The most suggestions of a server that are listed. */
    var completionMax: Int
        get() = whole(COMPLETION_MAX, DEFAULT_COMPLETION_MAX, COMPLETION_MAX_RANGE)
        set(v) = store.put(COMPLETION_MAX, v.coerceIn(COMPLETION_MAX_RANGE))

    /** How many suggestions show before the list scrolls. */
    var completionRows: Int
        get() = whole(COMPLETION_ROWS, DEFAULT_COMPLETION_ROWS, COMPLETION_ROWS_RANGE)
        set(v) = store.put(COMPLETION_ROWS, v.coerceIn(COMPLETION_ROWS_RANGE))

    // ------------------------------------------------------------------ formatting

    var formatOnSave: Boolean
        get() = flag(FORMAT_ON_SAVE, false)
        set(v) = store.put(FORMAT_ON_SAVE, v)

    // ------------------------------------------------------------------ reading and writing

    private fun flag(key: String, fallback: Boolean): Boolean = store.get(key) as? Boolean ?: fallback

    private fun whole(key: String, fallback: Int, range: IntRange): Int = (store.get(key) as? Int)?.takeIf { it in range } ?: fallback

    private fun <E : Keyed> choice(key: String, all: Array<E>, fallback: E): E {
        val saved = store.get(key) as? String ?: return fallback
        return all.firstOrNull { it.key == saved } ?: fallback
    }

    /** Puts every choice of this class back to what it was before anything was changed. */
    fun reset() {
        for (k in FLAGS.keys + WHOLES.keys + CHOICES.keys) store.put(k, null)
    }

    /** What a saved name of this class holds, for the settings backup. */
    class KeyInfo(val type: Type, val range: IntRange? = null, val options: Set<String> = emptySet()) {
        enum class Type { FLAG, WHOLE, CHOICE }
    }

    companion object {
        private const val PREFIX = "ui."

        const val TAP = PREFIX + "tap"
        const val POPUP_LINES = PREFIX + "popup_lines"
        const val POPUP_HEIGHT = PREFIX + "popup_height"
        const val POPUP_SECONDS = PREFIX + "popup_seconds"
        const val HOVER_DELAY = PREFIX + "hover_delay"
        const val MARKDOWN = PREFIX + "markdown"
        const val POPUP_ACTIONS = PREFIX + "popup_actions"
        const val POPUP_EXPANDED = PREFIX + "popup_expanded"
        const val SHOWN = PREFIX + "shown"
        const val INLINE = PREFIX + "inline"
        const val EDGE = PREFIX + "edge_marks"
        const val CHIP = PREFIX + "status_chip"
        const val CHIP_HINTS = PREFIX + "chip_hints"
        const val OFFER_SETUP = PREFIX + "offer_setup"
        const val EASY_TAPS = PREFIX + "easy_taps"
        const val STRIKE_DEPRECATED = PREFIX + "strike_deprecated"
        const val FIXES = PREFIX + "fixes_in_popup"
        const val SIGNATURE = PREFIX + "signature"
        const val SIGNATURE_FOLLOWS = PREFIX + "signature_follows"
        const val COMPLETION_DETAILS = PREFIX + "completion_details"
        const val COMPLETION_KINDS = PREFIX + "completion_kinds"
        const val COMPLETION_IMPORTS = PREFIX + "completion_imports"
        const val COMPLETION_FUZZY = PREFIX + "completion_fuzzy"
        const val COMPLETION_MAX = PREFIX + "completion_max"
        const val COMPLETION_ROWS = PREFIX + "completion_rows"
        const val FORMAT_ON_SAVE = PREFIX + "format_on_save"
        const val FADE_UNUSED = PREFIX + "fade_unused"
        const val HIGHLIGHT_USES = PREFIX + "highlight_uses"
        const val SEMANTIC = PREFIX + "semantic_colors"
        const val SEMANTIC_MAX = PREFIX + "semantic_max"
        const val INLAY = PREFIX + "inlay_hints"
        const val INLAY_KINDS = PREFIX + "inlay_kinds"
        const val INLAY_MAX = PREFIX + "inlay_max"
        const val INLAY_HIDE_TYPING = PREFIX + "inlay_hide_typing"
        const val LENS = PREFIX + "code_lens"
        const val LENS_KINDS = PREFIX + "lens_kinds"
        const val LENS_MAX = PREFIX + "lens_max"
        const val SYMBOL_KINDS = PREFIX + "symbol_kinds"
        const val SYMBOL_MAX = PREFIX + "symbol_max"
        const val HIERARCHY = PREFIX + "hierarchy"
        const val SELECTION_RANGES = PREFIX + "selection_ranges"
        const val FOLDING_RANGES = PREFIX + "folding_ranges"
        const val BREADCRUMBS = PREFIX + "breadcrumbs"
        const val DOCUMENT_LINKS = PREFIX + "document_links"
        const val LINKS_MARKED = PREFIX + "links_marked"
        const val HIERARCHY_DEPTH = PREFIX + "hierarchy_depth"
        const val HIERARCHY_MAX = PREFIX + "hierarchy_max"

        const val DEFAULT_POPUP_LINES = 3
        const val DEFAULT_POPUP_HEIGHT = 45
        // It stays until the text is touched elsewhere: a reason is often longer to read than any timeout.
        const val DEFAULT_POPUP_SECONDS = 0
        const val DEFAULT_HOVER_DELAY = 600
        const val DEFAULT_COMPLETION_MAX = 40
        const val DEFAULT_COMPLETION_ROWS = 6
        const val DEFAULT_SEMANTIC_MAX = 300_000
        const val DEFAULT_INLAY_MAX = 100_000
        const val DEFAULT_LENS_MAX = 200_000
        const val DEFAULT_SYMBOL_MAX = WorkspaceSymbols.DEFAULT_MAX

        val POPUP_LINES_RANGE = 1..30
        val POPUP_HEIGHT_RANGE = 20..80
        val POPUP_SECONDS_RANGE = 0..300
        val HOVER_DELAY_RANGE = 0..5000
        val COMPLETION_MAX_RANGE = 5..200
        val COMPLETION_ROWS_RANGE = 3..12
        val SEMANTIC_MAX_RANGE = 10_000..3_000_000
        val INLAY_MAX_RANGE = 10_000..3_000_000
        val LENS_MAX_RANGE = 10_000..3_000_000
        val SYMBOL_MAX_RANGE = 10..1000
        val HIERARCHY_DEPTH_RANGE = 1..30
        val HIERARCHY_MAX_RANGE = 10..500

        val POPUP_LINES_PRESETS = listOf(2, 3, 5, 8)
        val POPUP_HEIGHT_PRESETS = listOf(30, 45, 60)
        val POPUP_SECONDS_PRESETS = listOf(0, 8, 15, 30)
        val HOVER_DELAY_PRESETS = listOf(0, 300, 600, 1000)
        val COMPLETION_MAX_PRESETS = listOf(20, 40, 80)
        val COMPLETION_ROWS_PRESETS = listOf(4, 6, 8)
        val SEMANTIC_MAX_PRESETS = listOf(100_000, 300_000, 1_000_000)
        val INLAY_MAX_PRESETS = listOf(50_000, 100_000, 300_000)
        val LENS_MAX_PRESETS = listOf(100_000, 200_000, 500_000)
        val SYMBOL_MAX_PRESETS = listOf(30, 100, 300)
        val HIERARCHY_DEPTH_PRESETS = listOf(4, 8, 12)
        val HIERARCHY_MAX_PRESETS = listOf(30, 100, 300)

        /** Every on/off choice, with what it is when nothing was chosen. */
        val FLAGS: Map<String, Boolean> = mapOf(
            MARKDOWN to true, POPUP_ACTIONS to true, EDGE to true, CHIP to true, FIXES to true, SIGNATURE to true,
            SIGNATURE_FOLLOWS to true, COMPLETION_DETAILS to true, COMPLETION_KINDS to true, COMPLETION_IMPORTS to true,
            COMPLETION_FUZZY to true, FORMAT_ON_SAVE to false, POPUP_EXPANDED to false, CHIP_HINTS to true,
            EASY_TAPS to true, STRIKE_DEPRECATED to true, FADE_UNUSED to true, HIGHLIGHT_USES to true, OFFER_SETUP to true,
            SEMANTIC to true, INLAY to true, INLAY_HIDE_TYPING to true, LENS to true, HIERARCHY to true, SELECTION_RANGES to true,
            FOLDING_RANGES to true, BREADCRUMBS to true, DOCUMENT_LINKS to true, LINKS_MARKED to true,
        )

        val WHOLES: Map<String, IntRange> = mapOf(
            POPUP_LINES to POPUP_LINES_RANGE, POPUP_HEIGHT to POPUP_HEIGHT_RANGE, POPUP_SECONDS to POPUP_SECONDS_RANGE,
            HOVER_DELAY to HOVER_DELAY_RANGE, COMPLETION_MAX to COMPLETION_MAX_RANGE, COMPLETION_ROWS to COMPLETION_ROWS_RANGE,
            SEMANTIC_MAX to SEMANTIC_MAX_RANGE, INLAY_MAX to INLAY_MAX_RANGE, LENS_MAX to LENS_MAX_RANGE,
            SYMBOL_MAX to SYMBOL_MAX_RANGE, HIERARCHY_DEPTH to HIERARCHY_DEPTH_RANGE, HIERARCHY_MAX to HIERARCHY_MAX_RANGE,
        )

        val CHOICES: Map<String, Set<String>> = mapOf(
            TAP to Tap.values().map { it.key }.toSet(),
            SHOWN to Shown.values().map { it.key }.toSet(),
            INLINE to Inline.values().map { it.key }.toSet(),
            INLAY_KINDS to InlayKinds.values().map { it.key }.toSet(),
            LENS_KINDS to LensKinds.values().map { it.key }.toSet(),
            SYMBOL_KINDS to SymbolKinds.values().map { it.key }.toSet(),
        )

        /** What a saved name of this class holds; null for any other name. */
        fun kindOf(key: String): KeyInfo? {
            if (key in FLAGS) return KeyInfo(KeyInfo.Type.FLAG)
            WHOLES[key]?.let { return KeyInfo(KeyInfo.Type.WHOLE, range = it) }
            CHOICES[key]?.let { return KeyInfo(KeyInfo.Type.CHOICE, options = it) }
            return null
        }
    }
}
