package com.whatcode.settings.sync

import com.whatcode.settings.ValueStore

/** Where the sync file is: a folder (the file is made inside it) or one file. */
class Place(val kind: Kind, val uri: String, val label: String) {
    enum class Kind(val key: String) { FOLDER("folder"), FILE("file") }

    companion object {
        const val MAX_TEXT = 2_000

        /** Null unless [uri] is the address of a document tree or a document that the system handed out. */
        fun of(kind: Kind, uri: String, label: String): Place? {
            if (!uri.startsWith("content://") || uri.length > MAX_TEXT || uri.any { it < ' ' }) return null
            return Place(kind, uri, label.filter { it >= ' ' }.take(200).ifEmpty { uri.substringAfterLast('/') })
        }
    }
}

/**
 * The choices of settings sync and what it remembers between passes. Only [ENABLED] is part of a settings backup: the
 * place is an address that the system gave this device and means nothing on another, and the rest is bookkeeping. Off
 * until the person turns it on. No Android here (unit tested).
 */
class SyncSettings(private val values: ValueStore) {

    var enabled: Boolean
        get() = values.get(ENABLED) as? Boolean ?: false
        set(v) = values.put(ENABLED, v)

    var place: Place?
        get() {
            val kind = Place.Kind.values().firstOrNull { it.key == values.get(KIND) } ?: return null
            return Place.of(kind, values.get(URI) as? String ?: return null, values.get(LABEL) as? String ?: "")
        }
        set(p) {
            values.put(KIND, p?.kind?.key)
            values.put(URI, p?.uri)
            values.put(LABEL, p?.label)
            // A new place has never been made the same as this device.
            base = null
        }

    /** What both sides held when they were last made the same. */
    var base: SyncPlan.Base?
        get() {
            val local = values.get(BASE_LOCAL) as? String ?: return null
            val remote = values.get(BASE_REMOTE) as? String ?: return null
            return SyncPlan.Base(local, remote)
        }
        set(b) {
            values.put(BASE_LOCAL, b?.local)
            values.put(BASE_REMOTE, b?.remote)
        }

    /** How the last pass ended, or null when none has. */
    val lastOutcome: Outcome? get() = Outcome.values().firstOrNull { it.name == values.get(LAST_OUTCOME) }

    /** The last pass's words for the person. */
    val lastWords: String get() = values.get(LAST_WORDS) as? String ?: ""

    /** When the last pass ended, in milliseconds since 1970; 0 when none has. */
    val lastAt: Long get() = (values.get(LAST_AT) as? String)?.toLongOrNull() ?: 0L

    fun saveResult(outcome: Outcome, words: String, at: Long) {
        values.put(LAST_OUTCOME, outcome.name)
        values.put(LAST_WORDS, words.take(500))
        values.put(LAST_AT, at.toString())
    }

    /** Turns sync off and forgets the place and how the last pass ended. The file itself is not touched. */
    fun reset() {
        for (name in listOf(ENABLED, KIND, URI, LABEL, BASE_LOCAL, BASE_REMOTE, LAST_OUTCOME, LAST_WORDS, LAST_AT)) {
            values.put(name, null)
        }
    }

    companion object {
        const val FILE = "settings_sync"
        const val ENABLED = "enabled"
        private const val KIND = "place_kind"
        private const val URI = "place_uri"
        private const val LABEL = "place_label"
        private const val BASE_LOCAL = "base_local"
        private const val BASE_REMOTE = "base_remote"
        private const val LAST_OUTCOME = "last_outcome"
        private const val LAST_WORDS = "last_words"
        private const val LAST_AT = "last_at"
    }
}
