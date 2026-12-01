package com.whatcode.lsp

import com.whatcode.settings.ValueStore

/**
 * The choices of Settings > Tools > Language servers: for each language of the editor, whether its server is used and
 * the address of that server as `host:port`. The server is reached over a plain TCP socket. No Android here (unit tested).
 */
class LspSettings(private val store: ValueStore) {

    /** A server's address. */
    data class Address(val host: String, val port: Int) {
        override fun toString(): String = if (':' in host) "[$host]:$port" else "$host:$port"
    }

    fun enabled(language: String): Boolean = store.get(key(language, ON)) as? Boolean ?: false

    fun setEnabled(language: String, on: Boolean) = store.put(key(language, ON), on)

    /** What was typed as the address, as it was saved; "" when none. */
    fun addressText(language: String): String = (store.get(key(language, ADDRESS)) as? String)?.takeIf { parse(it) != null } ?: ""

    /** Saves [text] as the address; returns false, and saves nothing, when it is not `host:port`. An empty text clears it. */
    fun setAddress(language: String, text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) {
            store.put(key(language, ADDRESS), null)
            return true
        }
        val a = parse(t) ?: return false
        store.put(key(language, ADDRESS), a.toString())
        return true
    }

    /** The address to connect to for [language]: only when it is switched on and has a good address. */
    fun server(language: String): Address? = if (enabled(language)) parse(addressText(language)) else null

    /** True when [language] is switched on but has no address yet. */
    fun needsAddress(language: String): Boolean = enabled(language) && addressText(language).isEmpty()

    companion object {
        const val FILE = "lsp"
        private const val ON = "on"
        private const val ADDRESS = "address"

        /** The name a language is saved under: lower case, letters and digits, with `+` and `#` spelled out. */
        fun slug(language: String): String =
            language.lowercase().replace("+", "p").replace("#", "sharp").replace(Regex("[^a-z0-9]+"), "_").trim('_')

        fun key(language: String, what: String): String = "${slug(language)}.$what"

        /** True when [key] is a name this class saves under (for the settings backup). */
        fun isOn(key: String): Boolean = key.endsWith(".$ON") && key.length > ON.length + 1 && key.substringBeforeLast('.').all { it in 'a'..'z' || it in '0'..'9' || it == '_' }

        fun isAddressKey(key: String): Boolean =
            key.endsWith(".$ADDRESS") && key.length > ADDRESS.length + 1 && key.substringBeforeLast('.').all { it in 'a'..'z' || it in '0'..'9' || it == '_' }

        /**
         * Reads `host:port`: a name or an IPv4 address, or an IPv6 address in square brackets, then a port from 1 to
         * 65535. No spaces, no scheme and no path.
         */
        fun parse(text: String): Address? {
            val t = text.trim()
            if (t.isEmpty() || t.any { it.isWhitespace() } || "://" in t || '/' in t) return null
            val host: String
            val portText: String
            if (t.startsWith("[")) {
                val close = t.indexOf(']')
                if (close < 2 || t.getOrNull(close + 1) != ':') return null
                host = t.substring(1, close)
                portText = t.substring(close + 2)
                if (!host.all { it.isLetterOrDigit() || it == ':' || it == '.' || it == '%' } || ':' !in host) return null
            } else {
                val colon = t.lastIndexOf(':')
                if (colon < 1 || t.indexOf(':') != colon) return null
                host = t.substring(0, colon)
                portText = t.substring(colon + 1)
                if (!host.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' } || host.startsWith(".") || host.endsWith(".")) return null
            }
            val port = portText.toIntOrNull() ?: return null
            if (port !in 1..65535 || portText.length > 5) return null
            return Address(host, port)
        }

        /** The `languageId` a server expects for the editor's [language]. */
        fun languageId(language: String): String = when (language) {
            "C++" -> "cpp"
            "C#" -> "csharp"
            "Shell" -> "shellscript"
            "Go module" -> "go.mod"
            "JSON with comments" -> "jsonc"
            "Gradle" -> "groovy"
            "F#" -> "fsharp"
            "Batch" -> "bat"
            "Protocol Buffers" -> "proto"
            "Assembly" -> "asm"
            else -> language.lowercase()
        }
    }
}
