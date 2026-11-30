package com.whatcode.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The page's own descriptions of results (as the in-page script wrote them) in, the rows of text out. */
class ConsoleTreeTest {

    private fun tree(json: String): ConsoleTree = ConsoleTree(ConsoleOutcome.parse(json)!!)

    private val array = """{"ok":true,"v":{"t":"object","c":"Array","k":"a","n":3,"p":[["0",{"t":"number","v":"1"}],["1",{"t":"string","v":"a"}],["2",{"t":"object","c":"Object","k":"o","n":1,"p":[["x",{"t":"number","v":"1"}]]}]]}}"""

    // ------------------------------------------------------------------ opening and closing

    @Test
    fun anArrayIsOneLineUntilItIsOpened() {
        val t = tree(array)
        assertEquals("\u2190 \u25B8 (3) [1, \"a\", {\u2026}]", t.text())
        assertTrue(t.toggle(0))
        assertEquals(
            listOf("\u2190 \u25BE Array(3)", "    0: 1", "    1: \"a\"", "  \u25B8 2: {x: 1}"),
            t.rows().map { it.text },
        )
        assertTrue(t.toggle(3))
        assertEquals(
            listOf("\u2190 \u25BE Array(3)", "    0: 1", "    1: \"a\"", "  \u25BE 2: Object", "      x: 1"),
            t.rows().map { it.text },
        )
        assertTrue(t.toggle(3))
        assertTrue(t.toggle(0))
        assertEquals("\u2190 \u25B8 (3) [1, \"a\", {\u2026}]", t.text())
    }

    @Test
    fun rowsSayWhetherTheyOpen() {
        val t = tree(array)
        assertTrue(t.rows()[0].expandable)
        assertFalse(t.rows()[0].expanded)
        t.toggle(0)
        assertTrue(t.rows()[0].expanded)
        assertFalse(t.rows()[1].expandable)
        assertFalse(t.toggle(1))
        assertFalse(t.toggle(99))
        assertFalse(t.toggle(-1))
    }

    // ------------------------------------------------------------------ the kinds of value

    @Test
    fun mapsSetsTypedArraysAndInstances() {
        assertEquals(
            "\u2190 \u25B8 Map(2) {\"a\" => 1, Object {\u2026} => 2}",
            tree("""{"ok":true,"v":{"t":"object","c":"Map","k":"m","n":2,"p":[["\"a\"",{"t":"number","v":"1"}],["Object {…}",{"t":"number","v":"2"}]]}}""").text(),
        )
        assertEquals(
            "\u2190 \u25B8 Set(2) {1, 2}",
            tree("""{"ok":true,"v":{"t":"object","c":"Set","k":"s","n":2,"p":[["0",{"t":"number","v":"1"}],["1",{"t":"number","v":"2"}]]}}""").text(),
        )
        assertEquals(
            "\u2190 \u25B8 Uint8Array(3) [1, 2, 3]",
            tree("""{"ok":true,"v":{"t":"object","c":"Uint8Array","k":"a","n":3,"p":[["0",{"t":"number","v":"1"}],["1",{"t":"number","v":"2"}],["2",{"t":"number","v":"3"}]]}}""").text(),
        )
        assertEquals(
            "\u2190 \u25B8 Point {x: 1, y: 2}",
            tree("""{"ok":true,"v":{"t":"object","c":"Point","k":"o","n":2,"p":[["x",{"t":"number","v":"1"}],["y",{"t":"number","v":"2"}]]}}""").text(),
        )
    }

    @Test
    fun emptyOnesCyclesGettersAndDeepOnes() {
        assertEquals("\u2190 {}", tree("""{"ok":true,"v":{"t":"object","c":"Object","k":"o","n":0,"p":[]}}""").text())
        assertEquals("\u2190 (0) []", tree("""{"ok":true,"v":{"t":"object","c":"Array","k":"a","n":0,"p":[]}}""").text())
        assertEquals(
            "\u2190 \u25B8 {self: [Circular]}",
            tree("""{"ok":true,"v":{"t":"object","c":"Object","k":"o","n":1,"p":[["self",{"t":"circular"}]]}}""").text(),
        )
        assertEquals(
            "\u2190 \u25B8 {g: (...), v: 2}",
            tree("""{"ok":true,"v":{"t":"object","c":"Object","k":"o","n":2,"p":[["g",{"t":"accessor"}],["v",{"t":"number","v":"2"}]]}}""").text(),
        )
        val deep = tree("""{"ok":true,"v":{"t":"object","c":"Object","k":"o","n":1,"p":[["a",{"t":"object","c":"Object","k":"o","n":1,"deep":true}]]}}""")
        assertEquals("\u2190 \u25B8 {a: {\u2026}}", deep.text())
        deep.toggle(0)
        assertEquals(listOf("\u2190 \u25BE Object", "    a: {\u2026}"), deep.rows().map { it.text })
        assertFalse(deep.rows()[1].expandable)
    }

    @Test
    fun valuesThatAreNotObjects() {
        fun one(descriptor: String) = tree("""{"ok":true,"v":$descriptor}""").text()
        assertEquals("\u2190 undefined", one("""{"t":"undefined"}"""))
        assertEquals("\u2190 null", one("""{"t":"null"}"""))
        assertEquals("\u2190 true", one("""{"t":"boolean","v":true}"""))
        assertEquals("\u2190 -0", one("""{"t":"number","v":"-0"}"""))
        assertEquals("\u2190 NaN", one("""{"t":"number","v":"NaN"}"""))
        assertEquals("\u2190 10n", one("""{"t":"bigint","v":"10n"}"""))
        assertEquals("\u2190 Symbol(s)", one("""{"t":"symbol","v":"Symbol(s)"}"""))
        assertEquals("\u2190 \u0192 (anonymous)(x)", one("""{"t":"function","v":"(anonymous)(x)"}"""))
        assertEquals("\u2190 class P", one("""{"t":"function","v":"P","cls":true}"""))
        assertEquals("\u2190 Thu Jan 01 1970", one("""{"t":"object","c":"Date","k":"d","s":"Thu Jan 01 1970"}"""))
        assertEquals("\u2190 /a+/gi", one("""{"t":"object","c":"RegExp","k":"d","s":"/a+/gi"}"""))
        assertEquals("\u2190 <div id=\"a\">", one("""{"t":"object","c":"HTMLDivElement","k":"d","s":"<div id=\"a\">"}"""))
        assertEquals("\u2190 Promise", one("""{"t":"object","c":"Promise","k":"d","s":""}"""))
    }

    @Test
    fun stringsAreQuotedAndEscaped() {
        assertEquals("\u2190 \"a\\nb\\\"c\\\\d\"", tree("""{"ok":true,"v":{"t":"string","v":"a\nb\"c\\d"}}""").text())
        val long = "x".repeat(3000)
        val text = tree("""{"ok":true,"v":{"t":"string","v":"$long"}}""").text()
        assertEquals("\u2190 \"" + "x".repeat(2000) + "\u2026\"", text)
        // A string the page cut off says so.
        assertTrue(tree("""{"ok":true,"v":{"t":"string","v":"abc","more":10}}""").text().endsWith("abc\u2026\""))
    }

    @Test
    fun longObjectsAreCutInThePreviewAndSayHowManyAreLeft() {
        val props = (0 until 30).joinToString(",") { """["k$it",{"t":"number","v":"$it"}]""" }
        val t = tree("""{"ok":true,"v":{"t":"object","c":"Object","k":"o","n":30,"p":[$props]}}""")
        val line = t.text()
        assertTrue(line, line.startsWith("\u2190 \u25B8 {k0: 0, k1: 1, k2: 2"))
        assertTrue(line, line.endsWith(", \u2026}"))
        assertTrue(line.length < 120)
        val some = tree("""{"ok":true,"v":{"t":"object","c":"Object","k":"o","n":150,"p":[["a",{"t":"number","v":"1"}]],"m":149}}""")
        some.toggle(0)
        assertEquals("    \u2026 149 more", some.rows().last().text)
    }

    // ------------------------------------------------------------------ failures and promises

    @Test
    fun anErrorShowsItsMessageAndOpensToItsStack() {
        val t = tree("""{"ok":false,"name":"TypeError","message":"boom","stack":"TypeError: boom\n    at f (x.js:1:1)\n    at g (x.js:2:2)"}""")
        assertEquals("\u2715 \u25B8 TypeError: boom", t.text())
        t.toggle(0)
        assertEquals(
            listOf("\u2715 \u25BE TypeError: boom", "    TypeError: boom", "    at f (x.js:1:1)", "    at g (x.js:2:2)"),
            t.rows().map { it.text },
        )
        assertEquals(ConsoleTree.Kind.ERROR, t.rows()[0].spans[0].kind)
        // Tapping a stack line does nothing, and the first row still closes it.
        assertFalse(t.toggle(2))
        assertTrue(t.toggle(0))
        assertEquals(1, t.rows().size)
    }

    @Test
    fun anErrorWithOnlyItsMessageHasNothingToOpen() {
        val t = tree("""{"ok":false,"name":"SyntaxError","message":"Unexpected end of input","stack":"SyntaxError: Unexpected end of input"}""")
        assertEquals("\u2715 SyntaxError: Unexpected end of input", t.text())
        assertFalse(t.rows()[0].expandable)
    }

    @Test
    fun aThrownValueThatIsNotAnError() {
        assertEquals("\u2715 \"plain\"", tree("""{"ok":false,"r":{"t":"string","v":"plain"}}""").text())
    }

    @Test
    fun promisesSaySoInTheirArrow() {
        assertEquals("\u2190 Promise: 7", tree("""{"ok":true,"v":{"t":"number","v":"7"},"promise":true}""").text())
        assertEquals("\u2715 Promise rejected: RangeError: late", tree("""{"ok":false,"name":"RangeError","message":"late","stack":"","promise":true}""").text())
        assertEquals("\u2190 Promise {<pending after 30 s>}", ConsoleTree(ConsoleOutcome.stillPending(30)).text())
    }

    // ------------------------------------------------------------------ the copy

    @Test
    fun theCopyHasEveryEntryOpen() {
        assertEquals("(3) [\n  1,\n  \"a\",\n  {\n    x: 1\n  }\n]", tree(array).copyText())
        assertEquals("42", tree("""{"ok":true,"v":{"t":"number","v":"42"}}""").copyText())
        assertEquals(
            "Map(1) {\n  \"a\" => 1\n}",
            tree("""{"ok":true,"v":{"t":"object","c":"Map","k":"m","n":1,"p":[["\"a\"",{"t":"number","v":"1"}]]}}""").copyText(),
        )
        assertEquals(
            "TypeError: boom\n    at f (x.js:1:1)",
            tree("""{"ok":false,"name":"TypeError","message":"boom","stack":"TypeError: boom\n    at f (x.js:1:1)"}""").copyText(),
        )
    }

    @Test
    fun anUnreadableResultIsNotAnOutcome() {
        assertEquals(null, ConsoleOutcome.parse("not json"))
        assertEquals(null, ConsoleOutcome.parse("[1,2]"))
        assertEquals(null, ConsoleOutcome.parse("""{"v":{"t":"null"}}"""))
        assertNotNull(ConsoleOutcome.parse("""{"ok":true,"v":{"t":"null"}}"""))
    }
}
