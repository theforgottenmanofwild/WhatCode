package com.whatcode.lsp

import com.whatcode.settings.ValueStore

/**
 * The choices about the servers the app starts itself: for each server whether it may run, how long it may take to
 * start, its initialization options and which features are used; and for all of them the limit on how many run at once,
 * the idle time and lazy starting. Saved in the same file as [LspSettings]. No Android here (unit tested).
 */
class LspServerSettings(private val store: ValueStore) {

    enum class Feature(val key: String, val label: String, val onByDefault: Boolean) {
        HOVER("hover", "Hover", true),
        COMPLETION("completion", "Code completion", true),
        SIGNATURE("signature", "Signature help", true),
        DIAGNOSTICS("diagnostics", "Diagnostics", true),
        INLAY_HINTS("inlay", "Inlay hints", true),
        CODE_LENS("codelens", "Code lens", true),
        SEMANTIC_TOKENS("semantic", "Semantic colors", true),
        FORMATTING("formatting", "Formatting", true),
        CODE_ACTIONS("codeactions", "Quick fixes and code actions", true),
        NAVIGATION("navigation", "Definitions, references and symbols", true),
        HIERARCHY("hierarchy", "Call and type hierarchy", true),
        SELECTION_RANGES("selection", "Smarter expand selection", true),
        FOLDING("folding", "Folding blocks", true),
        LINKS("links", "Links in the text", true),
    }

    /** Switched on for this server; a server the person has not decided about is as [fallback] says. */
    fun enabled(id: String, fallback: Boolean): Boolean = store.get(key(id, ON)) as? Boolean ?: fallback

    fun setEnabled(id: String, on: Boolean) = store.put(key(id, ON), on)

    fun startTimeoutSeconds(id: String): Int =
        (store.get(key(id, TIMEOUT)) as? Int)?.takeIf { it in TIMEOUT_RANGE } ?: DEFAULT_TIMEOUT

    fun setStartTimeoutSeconds(id: String, seconds: Int) = store.put(key(id, TIMEOUT), seconds.coerceIn(TIMEOUT_RANGE))

    /** The initialization options as typed; "" when none. */
    fun initOptions(id: String): String =
        (store.get(key(id, OPTIONS)) as? String)?.takeIf { isInitOptions(it) } ?: ""

    /** Saves [text]; returns false, and saves nothing, when it is not a JSON object. A blank text removes the options. */
    fun setInitOptions(id: String, text: String): Boolean {
        if (text.isBlank()) {
            store.put(key(id, OPTIONS), null)
            return true
        }
        if (!isInitOptions(text)) return false
        store.put(key(id, OPTIONS), text.trim())
        return true
    }

    fun feature(id: String, feature: Feature): Boolean = store.get(key(id, feature.key)) as? Boolean ?: feature.onByDefault

    fun setFeature(id: String, feature: Feature, on: Boolean) = store.put(key(id, feature.key), on)

    /** Forgets every choice about the server [id]: whether it may run, its timeout, its options and its features. */
    fun reset(id: String) {
        for (what in listOf(ON, TIMEOUT, OPTIONS) + Feature.values().map { it.key }) store.put(key(id, what), null)
    }

    var maxRunning: Int
        get() = (store.get(MAX) as? Int)?.takeIf { it in MAX_RANGE } ?: DEFAULT_MAX
        set(v) = store.put(MAX, v.coerceIn(MAX_RANGE))

    /** Seconds a server with no open files is kept; [NEVER] keeps it, 0 stops it at once. */
    var idleSeconds: Int
        get() = (store.get(IDLE) as? Int)?.takeIf { it == NEVER || it in IDLE_RANGE } ?: DEFAULT_IDLE
        set(v) = store.put(IDLE, if (v == NEVER) NEVER else v.coerceIn(IDLE_RANGE))

    var onlyWhenNeeded: Boolean
        get() = store.get(LAZY) as? Boolean ?: true
        set(v) = store.put(LAZY, v)

    /** Start a server for a file that is in no project (no package.json, pyproject.toml and so on). */
    var looseFiles: Boolean
        get() = store.get(LOOSE) as? Boolean ?: true
        set(v) = store.put(LOOSE, v)

    /** The global choices as the scheduler takes them. */
    fun limits(): LspScheduler.Limits {
        val idle = idleSeconds
        return LspScheduler.Limits(maxRunning, if (idle == NEVER) -1L else idle * 1000L, onlyWhenNeeded)
    }

    companion object {
        const val DEFAULT_MAX = 2
        const val DEFAULT_TIMEOUT = 30
        const val DEFAULT_IDLE = 300
        const val NEVER = -1
        val MAX_RANGE = 1..16
        val TIMEOUT_RANGE = 5..600
        val IDLE_RANGE = 0..86_400
        val MAX_PRESETS = listOf(1, 2, 3, 4)
        val TIMEOUT_PRESETS = listOf(15, 30, 60, 120)
        val IDLE_PRESETS = listOf(60, 300, 900, 1800)
        const val MAX_OPTIONS = 16 * 1024

        const val MAX = "global.max"
        const val IDLE = "global.idle"
        const val LAZY = "global.lazy"
        const val LOOSE = "global.loose"
        private const val PREFIX = "server."
        private const val ON = "on"
        private const val TIMEOUT = "timeout"
        private const val OPTIONS = "options"

        fun key(id: String, what: String) = "$PREFIX$id.$what"

        fun isInitOptions(text: String): Boolean = text.length <= MAX_OPTIONS &&
            try {
                Json.parse(text.trim()) is Map<*, *>
            } catch (_: Exception) {
                false
            }

        private val ID = Regex("[a-z0-9][a-z0-9-]{0,39}")

        /** What a saved name of this class holds, for the settings backup; null for any other name. */
        fun kindOf(key: String): KeyKind? {
            when (key) {
                MAX -> return KeyKind.MAX
                IDLE -> return KeyKind.IDLE
                LAZY, LOOSE -> return KeyKind.FLAG
            }
            if (!key.startsWith(PREFIX)) return null
            val rest = key.removePrefix(PREFIX)
            val id = rest.substringBeforeLast('.', "")
            if (!ID.matches(id)) return null
            return when (val what = rest.substringAfterLast('.')) {
                ON -> KeyKind.FLAG
                TIMEOUT -> KeyKind.TIMEOUT
                OPTIONS -> KeyKind.OPTIONS
                else -> if (Feature.values().any { it.key == what }) KeyKind.FLAG else null
            }
        }
    }

    enum class KeyKind { FLAG, MAX, IDLE, TIMEOUT, OPTIONS }
}
