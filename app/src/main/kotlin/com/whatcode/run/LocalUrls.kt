package com.whatcode.run

/** Finds the address of a program that serves on this phone ("Local: http://localhost:5173/"). No Android here. */
object LocalUrls {
    private val address = Regex(
        """https?://(?:localhost|127\.0\.0\.1|0\.0\.0\.0|\[::1?])(?::(\d{2,5}))(?:/[^\s"'<>)\]]*)?""",
        RegexOption.IGNORE_CASE,
    )

    /** The last local address written in [lines], or null. A server prints its address once it is ready. */
    fun find(lines: List<String>): String? {
        for (i in lines.indices.reversed()) {
            val hit = address.findAll(lines[i]).lastOrNull() ?: continue
            val port = hit.groupValues[1].toIntOrNull() ?: continue
            if (port !in 1..65535) continue
            return clean(hit.value)
        }
        return null
    }

    /** The address as the web view should load it: a server that listens on every address is reached on localhost. */
    private fun clean(raw: String): String {
        val url = raw.trimEnd('.', ',', ';', ':', '!')
        return url.replace(Regex("""^(https?://)(?:0\.0\.0\.0|\[::1?])""", RegexOption.IGNORE_CASE)) { it.groupValues[1] + "localhost" }
    }

    /** True for an address on this phone, which the in-app web view may load. */
    fun isLocal(url: String): Boolean = address.find(url.trim())?.range?.first == 0
}
