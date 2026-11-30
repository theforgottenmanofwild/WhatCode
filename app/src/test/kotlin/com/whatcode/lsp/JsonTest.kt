package com.whatcode.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class JsonTest {

    @Test
    fun readsEveryKindOfValue() {
        val v = Json.parse("""{"a":1,"b":-2.5,"c":"x\ny\u00e9\"","d":[true,false,null],"e":{"f":{}},"g":1e3}""") as Map<*, *>
        assertEquals(1L, v["a"])
        assertEquals(-2.5, v["b"])
        assertEquals("x\nyé\"", v["c"])
        assertEquals(listOf(true, false, null), v["d"])
        assertEquals(emptyMap<String, Any?>(), (v["e"] as Map<*, *>)["f"])
        assertEquals(1000.0, v["g"])
    }

    @Test
    fun writesWhatItReadsAndEscapesControlCharacters() {
        val text = Json.write(mapOf("s" to "a\"b\\c\n\t\u0001", "n" to listOf(1, 2L, null, true), "m" to mapOf("k" to 1.5)))
        assertEquals("""{"s":"a\"b\\c\n\t\u0001","n":[1,2,null,true],"m":{"k":1.5}}""", text)
        val back = Json.parse(text) as Map<*, *>
        assertEquals("a\"b\\c\n\t\u0001", back["s"])
    }

    @Test
    fun badTextIsRefusedNotGuessed() {
        for (bad in listOf("", "{", "[1,]", "{\"a\"}", "\"open", "nul", "{} x", "[1 2]", "\"\\q\"", "-")) {
            try {
                Json.parse(bad)
                fail("accepted: $bad")
            } catch (_: Json.ParseException) {
            }
        }
    }

    @Test
    fun aVeryDeepNestingIsRefusedInsteadOfOverflowingTheStack() {
        try {
            Json.parse("[".repeat(10_000))
            fail("accepted")
        } catch (_: Json.ParseException) {
        }
        assertTrue(Json.parse("[".repeat(60) + "]".repeat(60)) is List<*>)
        assertNull(Json.parse(" null "))
    }
}
