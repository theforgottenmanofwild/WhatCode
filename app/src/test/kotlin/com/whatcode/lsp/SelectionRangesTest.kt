package com.whatcode.lsp

import com.whatcode.editor.SelectionExpander
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The steps a language server gives to "expand selection": how an answer is read, how its stretches become offsets in
 * the text on screen, and the client's side against scripted servers (what is declared, what is asked, and that a
 * server that is silent, refuses or cannot do it is never a failure of the editor).
 */
class SelectionRangesTest {

    private val open = CopyOnWriteArrayList<LspConnection>()

    @After
    fun tearDown() = open.forEach { runCatching { it.close() } }

    private fun client(server: ScriptedServer): LspClient {
        val c = server.connect()
        open.add(c)
        return LspClient(c)
    }

    private fun at(line: Int, character: Int) = mapOf("line" to line, "character" to character)

    private fun range(l1: Int, c1: Int, l2: Int, c2: Int) = mapOf("start" to at(l1, c1), "end" to at(l2, c2))

    /** The answer for one place: the smallest range first, each with the next bigger as its parent. */
    private fun nested(vararg ranges: Map<String, Any?>): Map<String, Any?> {
        var node: Map<String, Any?>? = null
        for (r in ranges.reversed()) node = if (node == null) mapOf("range" to r) else mapOf("range" to r, "parent" to node)
        return node!!
    }

    private fun span(l1: Int, c1: Int, l2: Int, c2: Int) = TextSpan(l1, c1, l2, c2)

    private fun shown(chain: List<TextSpan>, text: String) = SelectionRanges.ranges(chain, text).map { text.substring(it.start, it.end) }

    // ------------------------------------------------------------------ reading the answer

    @Test
    fun theChainIsReadFromTheSmallestStretchOutwards() {
        val answer = listOf(nested(range(0, 4, 0, 5), range(0, 0, 0, 9), range(0, 0, 2, 1)))
        val chain = Lsp.selectionChain(answer)
        assertEquals(listOf(listOf(0, 4, 0, 5), listOf(0, 0, 0, 9), listOf(0, 0, 2, 1)), chain.map { listOf(it.startLine, it.startChar, it.endLine, it.endChar) })
    }

    @Test
    fun onlyTheFirstPlaceOfTheAnswerIsRead() {
        val answer = listOf(nested(range(0, 1, 0, 2)), nested(range(5, 1, 5, 2)))
        assertEquals(1, Lsp.selectionChain(answer).size)
        assertEquals(0, Lsp.selectionChain(answer)[0].startLine)
    }

    @Test
    fun anAnswerThatIsNothingOrNotAListIsNoChain() {
        assertTrue(Lsp.selectionChain(null).isEmpty())
        assertTrue(Lsp.selectionChain(emptyList<Any>()).isEmpty())
        assertTrue(Lsp.selectionChain("nope").isEmpty())
        assertTrue(Lsp.selectionChain(listOf(mapOf("range" to "x"))).isEmpty())
        assertTrue(Lsp.selectionChain(listOf(mapOf("parent" to mapOf("range" to range(0, 0, 1, 1))))).isEmpty())
    }

    @Test
    fun aBrokenParentEndsTheChainWhereItIsAndAVeryDeepChainIsReadAsFarAsTheLimit() {
        val broken = listOf(mapOf("range" to range(0, 1, 0, 2), "parent" to mapOf("range" to 7)))
        assertEquals(1, Lsp.selectionChain(broken).size)
        // 201 levels, each a little bigger than the one inside it.
        var node: Map<String, Any?> = mapOf("range" to range(0, 0, 1, 200))
        for (i in 199 downTo 0) node = mapOf("range" to range(0, 0, 1, i), "parent" to node)
        assertEquals(SelectionRanges.MAX_LEVELS, Lsp.selectionChain(listOf(node)).size)
    }

    // ------------------------------------------------------------------ the stretches in the text

    @Test
    fun theStretchesBecomeOffsetsInTheText() {
        val text = "val m = max(a, b)\nval n = 2"
        val chain = listOf(span(0, 12, 0, 13), span(0, 8, 0, 17), span(0, 0, 0, 17), span(0, 0, 1, 11))
        assertEquals(listOf("a", "max(a, b)", "val m = max(a, b)", text), shown(chain, text))
    }

    @Test
    fun anEmptyStretchOneThatDoesNotEncloseTheBeforeAndOneThatRepeatsAreLeftOut() {
        val text = "abcdef ghijkl"
        val chain = listOf(
            span(0, 2, 0, 3), // c
            span(0, 4, 0, 4), // empty
            span(0, 2, 0, 3), // the same again
            span(0, 8, 0, 12), // beside it, does not enclose
            span(0, 0, 0, 6), // abcdef
            span(0, 0, 0, 13), // everything
        )
        assertEquals(listOf("c", "abcdef", text), shown(chain, text))
    }

    @Test
    fun aPlaceBeyondTheEndOfALineOrOfTheTextIsPutAtTheEnd() {
        val text = "ab\ncd"
        assertEquals(listOf("ab", text), shown(listOf(span(0, 0, 0, 50), span(0, 0, 9, 9)), text))
    }

    @Test
    fun aWindowsLineEndingIsNotPartOfAStretch() {
        val text = "ab\r\ncd\r\nef"
        assertEquals(listOf("cd", "cd\r\nef"), shown(listOf(span(1, 0, 1, 99), span(1, 0, 2, 2)), text))
    }

    @Test
    fun noChainGivesNoStretches() {
        assertTrue(SelectionRanges.ranges(emptyList(), "abc").isEmpty())
        assertTrue(SelectionRanges.ranges(listOf(span(0, 1, 0, 1)), "abc").isEmpty())
    }

    @Test
    fun theLimitsAreWhatTheDocumentationSays() {
        assertEquals(64, SelectionRanges.MAX_LEVELS)
        assertEquals(1_000_000, SelectionRanges.MAX_CHARS)
        assertEquals(350L, SelectionRanges.REST_MS)
    }

    // ------------------------------------------------------------------ the client

    @Test
    fun theClientDeclaresTheAbilityAsNotRegisteredLaterAndReadsTheServers() {
        val server = ScriptedServer.withCapabilities(emptyMap())
        client(server).initialize()
        @Suppress("UNCHECKED_CAST")
        val document = (server.paramsOf("initialize").single()!!["capabilities"] as Map<String, Any?>)["textDocument"] as Map<String, Any?>
        assertEquals(mapOf("dynamicRegistration" to false), document["selectionRange"])
        assertTrue(client(ScriptedServer.withCapabilities(mapOf("selectionRangeProvider" to true))).initialize().selectionRange)
        assertTrue(client(ScriptedServer.withCapabilities(mapOf("selectionRangeProvider" to mapOf("workDoneProgress" to false)))).initialize().selectionRange)
        assertFalse(client(ScriptedServer.withCapabilities(mapOf("selectionRangeProvider" to false))).initialize().selectionRange)
        assertFalse(client(ScriptedServer.withCapabilities(emptyMap())).initialize().selectionRange)
    }

    @Test
    fun thePlaceIsSentAsAListOfOneAndTheChainComesBack() {
        val server = ScriptedServer.withCapabilities(mapOf("selectionRangeProvider" to true)) { method, _, _ ->
            if (method == "textDocument/selectionRange") listOf(nested(range(3, 4, 3, 7), range(3, 0, 3, 20))) else null
        }
        val c = client(server).also { it.initialize() }
        val chain = c.selectionRanges("file:///p/a.ts", 3, 5)
        assertEquals(2, chain.size)
        assertEquals(7, chain[0].endChar)
        assertEquals(
            Json.write(mapOf("textDocument" to mapOf("uri" to "file:///p/a.ts"), "positions" to listOf(at(3, 5)))),
            Json.write(server.paramsOf("textDocument/selectionRange").single()),
        )
    }

    @Test
    fun aServerThatCannotDoItIsNotAskedAndOneWithNothingGivesNothing() {
        val none = ScriptedServer.withCapabilities(emptyMap())
        assertTrue(client(none).also { it.initialize() }.selectionRanges("file:///p/a.ts", 0, 0).isEmpty())
        assertTrue(none.methods("textDocument/selectionRange").isEmpty())
        val quiet = ScriptedServer.withCapabilities(mapOf("selectionRangeProvider" to true))
        assertTrue(client(quiet).also { it.initialize() }.selectionRanges("file:///p/a.ts", 0, 0).isEmpty())
    }

    @Test
    fun aServerThatRefusesFailsTheAskAndNothingMore() {
        val server = ScriptedServer.withCapabilities(mapOf("selectionRangeProvider" to true)) { method, _, nth ->
            if (method == "textDocument/selectionRange") {
                if (nth == 0) ScriptedServer.Fail("still reading the project") else listOf(nested(range(0, 0, 0, 3)))
            } else {
                null
            }
        }
        val c = client(server).also { it.initialize() }
        assertTrue(runCatching { c.selectionRanges("file:///p/a.ts", 0, 1) }.isFailure)
        // It can be asked again, and the answer then is as good as any.
        assertEquals(1, c.selectionRanges("file:///p/a.ts", 0, 1).size)
    }

    @Test
    fun theStretchesOfAnAnswerFitTheExpanderTheyAreMadeFor() {
        val text = "fun f() {\n    val value = 1\n}"
        val chain = listOf(span(1, 8, 1, 13), span(1, 4, 1, 17), span(0, 0, 2, 1))
        val ranges = SelectionRanges.ranges(chain, text)
        val e = SelectionExpander()
        val from = text.indexOf("value") + 2
        var now = SelectionExpander.Range(from, from)
        val taken = ArrayList<String>()
        while (true) {
            now = e.expand(text, now.start, now.end, com.whatcode.editor.Highlighter.languageFor("Main.kt"), { false }, ranges) ?: break
            taken.add(text.substring(now.start, now.end))
        }
        assertEquals("value", taken.first())
        assertEquals("val value = 1", taken[1])
        assertEquals(text, taken.last())
    }
}
