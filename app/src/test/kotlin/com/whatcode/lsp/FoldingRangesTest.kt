package com.whatcode.lsp

import com.whatcode.editor.FoldRegion
import com.whatcode.editor.FoldRegions
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The blocks a language server gives to folding: how an answer is read, how its stretches of lines become the blocks the
 * editor folds, how they are put beside the editor's own, and the client's side against scripted servers (what is
 * declared, what is asked, and that a silent, refusing or unable server is never a failure of the editor).
 */
class FoldingRangesTest {

    private val open = CopyOnWriteArrayList<LspConnection>()

    @After
    fun tearDown() = open.forEach { runCatching { it.close() } }

    private fun client(server: ScriptedServer): LspClient {
        val c = server.connect()
        open.add(c)
        return LspClient(c)
    }

    private fun span(a: Int, b: Int, kind: String? = null) = FoldSpan(a, b, kind)

    /** The hidden text of each block, so a test reads what the person would no longer see. */
    private fun hidden(spans: List<FoldSpan>, text: String, min: Int = 1) =
        FoldingRanges.regions(spans, text, min).map { text.substring(it.start, it.end) }

    private val code = "fun a() {\n    one()\n    two()\n}\nfun b() {\n    three()\n}\n"

    // ------------------------------------------------------------------ reading the answer

    @Test
    fun theStretchesOfAnAnswerAreRead() {
        val answer = listOf(
            mapOf("startLine" to 0, "endLine" to 3),
            mapOf("startLine" to 4, "endLine" to 6, "kind" to "region", "collapsedText" to "..."),
        )
        val spans = Lsp.foldingSpans(answer)
        assertEquals(listOf(0 to 3, 4 to 6), spans.map { it.startLine to it.endLine })
        assertEquals(listOf(null, "region"), spans.map { it.kind })
    }

    @Test
    fun anEntryWithoutBothLinesOrThatIsNoObjectIsLeftOut() {
        val answer = listOf(mapOf("startLine" to 1), mapOf("endLine" to 4), "x", null, mapOf("startLine" to 2, "endLine" to 5))
        assertEquals(listOf(2 to 5), Lsp.foldingSpans(answer).map { it.startLine to it.endLine })
        assertTrue(Lsp.foldingSpans(null).isEmpty())
        assertTrue(Lsp.foldingSpans("nothing").isEmpty())
    }

    @Test
    fun noMoreThanTheLimitAreRead() {
        val answer = (0 until FoldingRanges.MAX_READ + 50).map { mapOf("startLine" to it, "endLine" to it + 2) }
        assertEquals(FoldingRanges.MAX_READ, Lsp.foldingSpans(answer).size)
    }

    // ------------------------------------------------------------------ from stretches of lines to blocks

    @Test
    fun theLinesAfterTheFirstUpToTheEndLineAreHiddenAndTheClosingLineStaysOnShow() {
        // As the real TypeScript server answers it: the stretches stop one line before the closing bracket.
        assertEquals(listOf("    one()\n    two()\n", "    three()\n"), hidden(listOf(span(0, 2), span(4, 5)), code))
    }

    @Test
    fun theBlocksFitTheOnesTheEditorFindsItself() {
        val local = FoldRegions.find(code, com.whatcode.editor.FoldBy.BRACKETS, 4, 1)
        val server = FoldingRanges.regions(listOf(span(0, 2), span(4, 5)), code, 1)
        assertEquals(local, server)
    }

    /** What the real TypeScript language server answered for this file, line for line. */
    private val tsFile = "import { x } from \"./b\";\n// region start\nexport class A {\n  run(): number {\n    if (x) {\n      return 1;\n    }\n    return 2;\n  }\n}\n// endregion\nconst jsx = 1;\n"

    @Test
    fun whatARealTypeScriptServerSaidFoldsTheClassTheMethodAndTheIf() {
        val real = Lsp.foldingSpans(
            listOf(
                mapOf("startLine" to 2, "endLine" to 8), mapOf("startLine" to 3, "endLine" to 7), mapOf("startLine" to 4, "endLine" to 5),
            ),
        )
        val blocks = FoldingRanges.regions(real, tsFile, 1)
        assertEquals(3, blocks.size)
        // The class hides its method but not its own closing bracket; the method keeps its closing bracket; the if hides its body.
        assertEquals("  run(): number {\n    if (x) {\n      return 1;\n    }\n    return 2;\n  }\n", tsFile.substring(blocks[0].start, blocks[0].end))
        assertEquals("    if (x) {\n      return 1;\n    }\n    return 2;\n", tsFile.substring(blocks[1].start, blocks[1].end))
        assertEquals("      return 1;\n", tsFile.substring(blocks[2].start, blocks[2].end))
        // They are the same blocks the editor finds by brackets, so a server never makes the markers jump.
        assertEquals(FoldRegions.find(tsFile, com.whatcode.editor.FoldBy.BRACKETS, 2, 1), blocks)
    }

    @Test
    fun whatARealHtmlServerSaidFoldsTheElementsWithTheirClosingTagsOnShow() {
        val html = "<!doctype html>\n<html>\n<head>\n  <link rel=\"stylesheet\" href=\"style.css\">\n  <script src=\"app.js\"></script>\n</head>\n<body>\n  <div class=\"box\">\n    <p>Hello</p>\n    <ul>\n      <li>one</li>\n      <li>two</li>\n    </ul>\n  </div>\n</body>\n</html>\n"
        val real = listOf(span(2, 4), span(9, 11), span(7, 12), span(6, 13), span(1, 14))
        val blocks = FoldingRanges.regions(real, html, 1)
        // Each block's last hidden line is the one before its closing tag, which stays on show.
        val lastHidden = blocks.map { html.substring(it.start, it.end).trimEnd('\n').substringAfterLast('\n').trim() }
        assertEquals(listOf("</body>", "<script src=\"app.js\"></script>", "</div>", "</ul>", "<li>two</li>"), lastHidden)
        // The html and body elements hide a block each, in the order of their first lines.
        assertEquals(listOf(1, 2, 6, 7, 9), blocks.map { html.substring(0, it.header).count { c -> c == '\n' } })
    }

    @Test
    fun aBlockHidesAtLeastTheFewestLinesAsked() {
        val spans = listOf(span(0, 2), span(4, 5))
        assertEquals(1, hidden(spans, code, min = 2).size)
        assertTrue(hidden(spans, code, min = 3).isEmpty())
        // Nothing smaller than one line can be asked for.
        assertEquals(2, hidden(spans, code, min = 0).size)
    }

    @Test
    fun anEmptyBackwardsOrOutOfTextStretchIsLeftOut() {
        val spans = listOf(span(2, 2), span(5, 3), span(-1, 4), span(40, 50), span(6, 9))
        assertTrue(hidden(spans, code).isEmpty())
    }

    @Test
    fun aBlockThatRunsPastTheTextStopsAtItsLastLine() {
        // The end line is far past the text: the last whole line is the last one hidden.
        assertEquals(listOf("    one()\n    two()\n}\nfun b() {\n    three()\n}\n"), hidden(listOf(span(0, 99)), code))
    }

    @Test
    fun aBlockCannotEndOnTheUnfinishedLastLine() {
        // A hidden text always ends with a line break, so the line that ends the text without one stays.
        val text = "if x:\n    a\n    b"
        assertEquals(listOf("    a\n"), hidden(listOf(span(0, 2)), text))
        assertTrue(hidden(listOf(span(0, 2)), "if x:\n    a", min = 1).isEmpty())
    }

    @Test
    fun twoStretchesFromOneLineGiveTheOneThatHidesTheMost() {
        assertEquals(listOf("    one()\n    two()\n"), hidden(listOf(span(0, 2), span(0, 1)), code))
    }

    @Test
    fun theBlocksComeInTheOrderOfTheirHeaders() {
        val found = FoldingRanges.regions(listOf(span(4, 6), span(0, 3)), code, 1)
        // The header of a block is where its first line starts.
        assertEquals(listOf(0, code.indexOf("fun b")), found.map { it.header })
    }

    @Test
    fun aTextWithNothingToFoldGivesNothing() {
        assertTrue(FoldingRanges.regions(emptyList(), code, 1).isEmpty())
        assertTrue(FoldingRanges.regions(listOf(span(0, 1)), "", 1).isEmpty())
        assertTrue(FoldingRanges.regions(listOf(span(0, 1)), "one line", 1).isEmpty())
    }

    // ------------------------------------------------------------------ beside the editor's own blocks

    @Test
    fun theServersBlockIsTakenWhereBothHaveOneUnderTheSameHeader() {
        val local = listOf(FoldRegion(0, 10, 30), FoldRegion(40, 50, 60))
        val server = listOf(FoldRegion(0, 10, 25), FoldRegion(70, 80, 90))
        assertEquals(listOf(FoldRegion(0, 10, 25), FoldRegion(40, 50, 60), FoldRegion(70, 80, 90)), FoldingRanges.merge(local, server))
    }

    @Test
    fun withNothingFromAServerTheEditorsOwnBlocksAreAsTheyWere() {
        val local = listOf(FoldRegion(0, 10, 30))
        assertEquals(local, FoldingRanges.merge(local, emptyList()))
        assertEquals(local, FoldingRanges.merge(emptyList(), local))
        assertTrue(FoldingRanges.merge(emptyList(), emptyList()).isEmpty())
    }

    @Test
    fun theBlocksOfAServerMoveWithTheTypingLikeTheEditorsOwn() {
        val blocks = FoldingRanges.regions(listOf(span(4, 6)), code, 1)
        // A line is typed at the start: the block moves down by as much.
        val moved = FoldRegions.shifted(blocks, 0, 0, 6)
        assertEquals(blocks[0].header + 6, moved[0].header)
        assertEquals(blocks[0].end + 6, moved[0].end)
    }

    @Test
    fun theLimitsAreWhatTheDocumentationSays() {
        assertEquals(5_000, FoldingRanges.MAX_READ)
        assertEquals(800L, FoldingRanges.AFTER_TYPING_MS)
        assertEquals(400L, FoldingRanges.FIRST_MS)
    }

    // ------------------------------------------------------------------ the client

    @Test
    fun theClientDeclaresWholeLinesAndTheRefreshAndReadsTheServers() {
        val server = ScriptedServer.withCapabilities(emptyMap())
        client(server).initialize()
        @Suppress("UNCHECKED_CAST")
        val caps = server.paramsOf("initialize").single()!!["capabilities"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val document = caps["textDocument"] as Map<String, Any?>
        // Compared as written, because a number read back from the wire is not always the same kind of number.
        assertEquals(
            Json.write(mapOf("dynamicRegistration" to false, "lineFoldingOnly" to true, "rangeLimit" to FoldingRanges.MAX_READ)),
            Json.write(document["foldingRange"]),
        )
        @Suppress("UNCHECKED_CAST")
        assertEquals(mapOf("refreshSupport" to true), (caps["workspace"] as Map<String, Any?>)["foldingRange"])
        assertTrue(client(ScriptedServer.withCapabilities(mapOf("foldingRangeProvider" to true))).initialize().foldingRange)
        assertTrue(client(ScriptedServer.withCapabilities(mapOf("foldingRangeProvider" to mapOf("workDoneProgress" to false)))).initialize().foldingRange)
        assertFalse(client(ScriptedServer.withCapabilities(mapOf("foldingRangeProvider" to false))).initialize().foldingRange)
        assertFalse(client(ScriptedServer.withCapabilities(emptyMap())).initialize().foldingRange)
    }

    @Test
    fun theFileIsAskedForAndTheBlocksComeBack() {
        val server = ScriptedServer.withCapabilities(mapOf("foldingRangeProvider" to true)) { method, _, _ ->
            if (method == "textDocument/foldingRange") listOf(mapOf("startLine" to 0, "endLine" to 3), mapOf("startLine" to 4, "endLine" to 6)) else null
        }
        val c = client(server).also { it.initialize() }
        assertEquals(listOf(0 to 3, 4 to 6), c.foldingRanges("file:///p/a.ts").map { it.startLine to it.endLine })
        assertEquals(
            Json.write(mapOf("textDocument" to mapOf("uri" to "file:///p/a.ts"))),
            Json.write(server.paramsOf("textDocument/foldingRange").single()),
        )
    }

    @Test
    fun aServerThatCannotDoItIsNotAskedAndOneWithNothingGivesNothing() {
        val none = ScriptedServer.withCapabilities(emptyMap())
        assertTrue(client(none).also { it.initialize() }.foldingRanges("file:///p/a.ts").isEmpty())
        assertTrue(none.methods("textDocument/foldingRange").isEmpty())
        val quiet = ScriptedServer.withCapabilities(mapOf("foldingRangeProvider" to true))
        assertTrue(client(quiet).also { it.initialize() }.foldingRanges("file:///p/a.ts").isEmpty())
    }

    @Test
    fun aServerThatRefusesFailsTheAskAndNothingMore() {
        val server = ScriptedServer.withCapabilities(mapOf("foldingRangeProvider" to true)) { method, _, nth ->
            if (method == "textDocument/foldingRange") {
                if (nth == 0) ScriptedServer.Fail("still reading the project") else listOf(mapOf("startLine" to 0, "endLine" to 2))
            } else {
                null
            }
        }
        val c = client(server).also { it.initialize() }
        assertTrue(runCatching { c.foldingRanges("file:///p/a.ts") }.isFailure)
        // It can be asked again, and the answer then is as good as any.
        assertEquals(1, c.foldingRanges("file:///p/a.ts").size)
    }

    @Test
    fun theServersRefreshRequestIsPassedOnAndAnswered() {
        val server = ScriptedServer.withCapabilities(mapOf("foldingRangeProvider" to true))
        val connection = server.connect().also { open.add(it) }
        val c = LspClient(connection)
        c.initialize()
        val kinds = CopyOnWriteArrayList<String>()
        c.onRefresh = { kinds.add(it) }
        // The scripted server cannot ask the client anything, so the request is made the way a server makes it.
        assertEquals(null, connection.onRequest("workspace/foldingRange/refresh", null))
        assertEquals(listOf("foldingRange"), kinds.toList())
    }
}
