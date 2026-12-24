package com.whatcode.assistant

import com.whatcode.remote.SecretLock
import com.whatcode.settings.ValueStore

/** The address of a service, as the assistant needs it: https only, a host, and an optional path such as `/v1`. */
class Endpoint(val text: String, val host: String) {

    /** Where a chat request is sent. */
    val chatUrl: String get() = "$text/chat/completions"

    companion object {
        private val AUTHORITY = Regex("""[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?(:[0-9]{1,5})?""")
        private const val MAX_PATH = 200

        /** The address [raw] stands for, or null when it is not an https address of a server (no user name, query or odd path). */
        fun parse(raw: String): Endpoint? {
            val all = raw.trim().trimEnd('/')
            if (!all.startsWith("https://")) return null
            val rest = all.removePrefix("https://")
            val authority = rest.substringBefore('/')
            val path = rest.substring(authority.length)
            if (!AUTHORITY.matches(authority)) return null
            if (path.length > MAX_PATH || path.any { it.isWhitespace() || it == '?' || it == '#' || it == '\\' || it == '%' }) return null
            if (path.split('/').any { it == ".." || it == "." }) return null
            val host = authority.lowercase()
            return Endpoint("https://$host$path", host)
        }
    }
}

/**
 * The choices for the assistant. [values] may be part of a settings backup; [secrets] never is. The key is locked
 * together with the host it was typed for and is only given back for that host, so changing the address (by hand or by
 * importing settings) never sends it somewhere else. The assistant is off until the person turns it on. No Android
 * here (unit tested).
 */
class AssistantSettings(private val values: ValueStore, private val secrets: ValueStore, private val lock: SecretLock) {

    var enabled: Boolean
        get() = values.get(ENABLED) as? Boolean ?: false
        set(v) = values.put(ENABLED, v)

    /** The saved address, or an empty text when none is saved or the saved one is no good. */
    var address: String
        get() = (values.get(ENDPOINT) as? String)?.let { Endpoint.parse(it)?.text } ?: ""
        set(v) = values.put(ENDPOINT, Endpoint.parse(v)?.text)

    var model: String
        get() = (values.get(MODEL) as? String)?.takeIf(::isModel) ?: ""
        set(v) = values.put(MODEL, v.trim().takeIf(::isModel))

    /** The most characters of text that are sent in one request. */
    var maxChars: Int
        get() = (values.get(MAX_CHARS) as? Int)?.takeIf { it in CHARS_RANGE } ?: DEFAULT_CHARS
        set(v) = values.put(MAX_CHARS, v.coerceIn(CHARS_RANGE))

    val endpoint: Endpoint? get() = Endpoint.parse(address)

    /** Locks [key] for the present address and saves it; null (or empty) removes it. False when there is no address to lock it to. */
    fun setKey(key: String?): Boolean {
        val clean = key?.trim().orEmpty()
        if (clean.isEmpty()) {
            secrets.put(KEY, null)
            return true
        }
        val host = endpoint?.host ?: return false
        secrets.put(KEY, lock.lock("$host\n$clean".toByteArray(Charsets.UTF_8)))
        return true
    }

    /** The key for the present address, or null. */
    fun key(): String? {
        val host = endpoint?.host ?: return null
        val locked = secrets.get(KEY) as? String ?: return null
        val plain = lock.open(locked)?.toString(Charsets.UTF_8) ?: return null
        return if (plain.substringBefore('\n') == host) plain.substringAfter('\n').takeIf { it.isNotEmpty() } else null
    }

    /** What is still to be set before a request can be sent, in words for the person; null when nothing is. */
    fun missing(): String? = when {
        !enabled -> "The assistant is off. Turn it on in Settings > Tools > Assistant."
        endpoint == null -> "Type the address of the service in Settings > Tools > Assistant."
        model.isEmpty() -> "Type the name of the model in Settings > Tools > Assistant."
        key() == null -> "Add your key in Settings > Tools > Assistant."
        else -> null
    }

    /** Turns the assistant off and forgets the address, the model and the limit. The key stays, tied to its address. */
    fun reset() {
        for (name in listOf(ENABLED, ENDPOINT, MODEL, MAX_CHARS)) values.put(name, null)
    }

    companion object {
        const val FILE = "assistant"
        const val ENABLED = "enabled"
        const val ENDPOINT = "endpoint"
        const val MODEL = "model"
        const val MAX_CHARS = "max_chars"
        const val KEY = "assistant.key"

        const val MAX_MODEL = 100
        const val DEFAULT_CHARS = 20_000

        /** A name of a model that can be saved: not empty, no spaces or control characters, at most [MAX_MODEL] long. */
        fun isModel(text: String) = text.isNotEmpty() && text.length <= MAX_MODEL && text.none { it < ' ' || it.isWhitespace() }
        val CHARS_RANGE = 1_000..200_000
        val CHARS_PRESETS = listOf(5_000, 20_000, 60_000)
    }
}
