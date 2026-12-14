package com.whatcode.plugins.registry

import com.whatcode.lsp.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RegistryTextTest {

    @Test
    fun wordsAreSplitTheWayTheRegistryGeneratorSplitsThem() {
        // The same file is read by the registry repository's test, with its own code.
        val cases = Json.parse(SampleRegistry.resource("/registry/tokens.json")) as List<*>
        assertTrue(cases.size >= 10)
        for (case in cases) {
            val m = case as Map<*, *>
            val text = m["text"] as String
            val tokens = RegistryText.tokenize(text)
            assertEquals("words of '$text'", m["tokens"], tokens)
            assertEquals("prefixes of '$text'", m["prefixes"], tokens.map { RegistryText.prefixOf(it) })
        }
    }

    @Test
    fun aWordCountsCharactersNotJavaChars() {
        assertEquals(listOf("\uD835\uDC9C\uD835\uDC9E"), RegistryText.tokenize("\uD835\uDC9C\uD835\uDC9E"))
        assertEquals("\uD835\uDC9C\uD835\uDC9E", RegistryText.prefixOf("\uD835\uDC9C\uD835\uDC9Ex"))
        assertEquals(emptyList<String>(), RegistryText.tokenize("\uD835\uDC9C"))
    }

    @Test
    fun textFromOutsideIsMadeSafeToShow() {
        assertEquals("a b c", RegistryText.clean("a\nb\u0000\u0007  c", 50))
        assertEquals("gnp.txt", RegistryText.clean("\u202Egnp.txt\u202C", 50))
        assertEquals("abc", RegistryText.clean("  abcdef", 5).let { it.take(3) })
        assertEquals(5, RegistryText.clean("abcdefghij", 5).length)
        // A cut never splits a pair of surrogates.
        val cut = RegistryText.clean("ab\uD835\uDC9C\uD835\uDC9C", 3)
        assertEquals("ab\uD835\uDC9C", cut)
    }
}
