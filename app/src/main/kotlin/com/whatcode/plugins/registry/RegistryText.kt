package com.whatcode.plugins.registry

/**
 * How a plugin registry splits words, the same way its generator does (lib/tokens.mjs in the registry repository): a
 * test reads the cases both sides must agree on. A word is a run of letters and digits in lower case, at least
 * [PREFIX_LENGTH] and at most [MAX_TOKEN] characters long, counting Unicode characters (code points), not Java chars.
 * A search file holds the words that start with the same [PREFIX_LENGTH] characters. No Android here (unit tested).
 */
object RegistryText {

    const val PREFIX_LENGTH = 2
    const val MAX_TOKEN = 30

    private val SEPARATORS = Regex("""[^\p{L}\p{N}]+""")

    /** The words of [text], in the order they come, without removing repeats. */
    fun tokenize(text: String): List<String> =
        text.lowercase().split(SEPARATORS).map { firstCharacters(it, MAX_TOKEN) }.filter { it.codePointCount(0, it.length) >= PREFIX_LENGTH }

    /** The part of a word that names its search file. */
    fun prefixOf(token: String): String = firstCharacters(token, PREFIX_LENGTH)

    private fun firstCharacters(text: String, count: Int): String {
        if (text.codePointCount(0, text.length) <= count) return text
        return text.substring(0, text.offsetByCodePoints(0, count))
    }

    /**
     * [text] from outside, made safe to show: control characters and the ones that turn text around become spaces,
     * runs of spaces become one, and what is left is cut to [max] characters.
     */
    fun clean(text: String, max: Int): String {
        val sb = StringBuilder(text.length)
        for (c in text) sb.append(if (c < ' ' || c == '\u007F' || c in '\u200E'..'\u200F' || c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069') ' ' else c)
        val one = sb.toString().replace(Regex(" {2,}"), " ").trim()
        return if (one.length <= max) one else firstCharacters(one, max)
    }
}
