package com.whatcode.lsp

import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The links a language server finds in a file: how an answer is read, how its places become offsets in the text, how the
 * links move with the typing, which one a tap is on, where a link leads, and the client's side against scripted servers
 * (what is declared, what is asked, how a link without a target is filled in, and that a silent, refusing or unable server
 * is never a failure of the editor).
 */
class DocumentLinksTest {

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

    private fun link(line: Int, from: Int, to: Int, target: String? = null) = DocLink(line, from, line, to, target)

    /** What the page server of the real servers sends for a page with a style sheet, a script and an address. */
    private val page = "<head>\n  <link rel=\"stylesheet\" href=\"style.css\">\n  <script src=\"app.js\"></script>\n</head>\n"

    // ------------------------------------------------------------------ reading the answer

    @Test
    fun theLinksOfAnAnswerAreReadWithTheirTargetsAndWords() {
        val answer = listOf(
            mapOf("range" to range(1, 31, 1, 40), "target" to "file:///p/style.css"),
            mapOf("range" to range(2, 15, 2, 21), "target" to "https://example.com/docs", "tooltip" to "Follow link"),
        )
        val links = Lsp.documentLinks(answer)
        assertEquals(listOf(1 to 31, 2 to 15), links.map { it.startLine to it.startChar })
        assertEquals(listOf(40, 21), links.map { it.endChar })
        assertEquals(listOf("file:///p/style.css", "https://example.com/docs"), links.map { it.target })
        assertEquals(listOf(null, "Follow link"), links.map { it.tooltip })
    }

    @Test
    fun aLinkWithoutATargetIsKeptBecauseTheServerMaySayLater() {
        val raw = mapOf("range" to range(0, 0, 0, 5), "data" to "x")
        val links = Lsp.documentLinks(listOf(raw, mapOf("range" to range(1, 0, 1, 3), "target" to "  ")))
        assertEquals(2, links.size)
        assertNull(links[0].target)
        assertNull(links[1].target)
        // What the server sent is kept, so the request that fills it in can hand it back.
        assertEquals("x", links[0].raw?.get("data"))
    }

    @Test
    fun anEntryWithoutARangeOrThatIsNoObjectIsLeftOut() {
        val answer = listOf(mapOf("target" to "file:///a"), "x", null, 4, mapOf("range" to range(3, 1, 3, 4), "target" to "file:///b"))
        assertEquals(listOf("file:///b"), Lsp.documentLinks(answer).map { it.target })
        assertTrue(Lsp.documentLinks(null).isEmpty())
        assertTrue(Lsp.documentLinks("nothing").isEmpty())
    }

    @Test
    fun noMoreThanTheLimitAreRead() {
        val many = (0 until DocumentLinks.MAX_READ + 50).map { mapOf("range" to range(it, 0, it, 3), "target" to "file:///a") }
        assertEquals(DocumentLinks.MAX_READ, Lsp.documentLinks(many).size)
    }

    // ------------------------------------------------------------------ places in the text

    @Test
    fun thePlacesBecomeOffsetsInTheText() {
        val styleAt = page.indexOf("style.css")
        val scriptAt = page.indexOf("app.js")
        val placed = DocumentLinks.place(listOf(link(1, 31, 40), link(2, 15, 21)), page)
        assertEquals(listOf(styleAt, scriptAt), placed.map { it.start })
        assertEquals(listOf("style.css", "app.js"), placed.map { page.substring(it.start, it.end) })
    }

    @Test
    fun theLinksComeInTextOrderWhateverOrderTheServerGaveThem() {
        val placed = DocumentLinks.place(listOf(link(2, 15, 21), link(1, 31, 40)), page)
        assertEquals(listOf("style.css", "app.js"), placed.map { page.substring(it.start, it.end) })
    }

    @Test
    fun ofTwoLinksThatOverlapTheFirstIsKept() {
        val placed = DocumentLinks.place(listOf(link(1, 31, 40, "a"), link(1, 35, 45, "b"), link(1, 40, 42, "c")), page)
        assertEquals(listOf("a", "c"), placed.map { it.link.target })
    }

    @Test
    fun anEmptyBackwardsOrTooLongLinkIsLeftOut() {
        val long = "x".repeat(DocumentLinks.MAX_SPAN + 10)
        val big = DocLink(0, 0, 0, DocumentLinks.MAX_SPAN + 5, "a")
        assertTrue(DocumentLinks.place(listOf(link(1, 5, 5), link(1, 9, 3), big), "$long\n  abcdefghijkl\n").isEmpty())
        assertTrue(DocumentLinks.place(emptyList(), page).isEmpty())
        assertTrue(DocumentLinks.place(listOf(link(0, 0, 3)), "").isEmpty())
    }

    @Test
    fun aPlacePastTheEndOfItsLineOrOfTheTextIsPutAtTheEnd() {
        val text = "ab\ncd"
        val placed = DocumentLinks.place(listOf(DocLink(0, 1, 0, 99, "a"), DocLink(1, 0, 9, 0, "b")), text)
        assertEquals(listOf("b", "cd"), placed.map { text.substring(it.start, it.end) })
    }

    @Test
    fun aLinkOverTwoLinesIsKeptAsOne() {
        val text = "see <a href=\"a\nb\">x</a>"
        val placed = DocumentLinks.place(listOf(DocLink(0, 13, 1, 1, "file:///a")), text)
        assertEquals(1, placed.size)
        assertEquals("a\nb", text.substring(placed[0].start, placed[0].end))
    }

    // ------------------------------------------------------------------ moving with the typing

    private fun placed(vararg spans: Pair<Int, Int>) = spans.map { PlacedLink(it.first, it.second, link(0, 0, 1)) }

    @Test
    fun aLinkAfterTheChangeMovesAndOneBeforeItStays() {
        val moved = DocumentLinks.shift(placed(5 to 9, 20 to 30), 12, 0, 3)
        assertEquals(listOf(5 to 9, 23 to 33), moved.map { it.start to it.end })
        val shrunk = DocumentLinks.shift(placed(5 to 9, 20 to 30), 12, 4, 0)
        assertEquals(listOf(5 to 9, 16 to 26), shrunk.map { it.start to it.end })
    }

    @Test
    fun aLinkTheChangeTouchesGoesBecauseTheServerWillSayAgain() {
        assertTrue(DocumentLinks.shift(placed(5 to 9), 6, 0, 1).isEmpty())
        assertTrue(DocumentLinks.shift(placed(5 to 9), 3, 4, 0).isEmpty())
        assertTrue(DocumentLinks.shift(placed(5 to 9), 8, 5, 1).isEmpty())
        // Changed in place (as long as it was before): the one the change is in goes, the other keeps its place.
        assertEquals(listOf(20 to 30), DocumentLinks.shift(placed(5 to 9, 20 to 30), 6, 2, 2).map { it.start to it.end })
    }

    @Test
    fun typingRightBesideALinkDoesNotTouchIt() {
        // At the first letter the link moves along; right after the last letter it stays.
        assertEquals(listOf(6 to 10), DocumentLinks.shift(placed(5 to 9), 5, 0, 1).map { it.start to it.end })
        assertEquals(listOf(5 to 9), DocumentLinks.shift(placed(5 to 9), 9, 0, 1).map { it.start to it.end })
        assertEquals(listOf(5 to 9), DocumentLinks.shift(placed(5 to 9), 20, 0, 0).map { it.start to it.end })
        assertTrue(DocumentLinks.shift(emptyList(), 0, 0, 1).isEmpty())
    }

    // ------------------------------------------------------------------ the link under a tap

    @Test
    fun theLinkUnderATapIsFoundAndTheEndOfItIsNotPartOfIt() {
        val links = placed(5 to 9, 20 to 30, 40 to 41)
        assertEquals(5, DocumentLinks.at(links, 5)?.start)
        assertEquals(5, DocumentLinks.at(links, 8)?.start)
        assertNull(DocumentLinks.at(links, 9))
        assertEquals(20, DocumentLinks.at(links, 25)?.start)
        assertEquals(40, DocumentLinks.at(links, 40)?.start)
        assertNull(DocumentLinks.at(links, 41))
        assertNull(DocumentLinks.at(links, 0))
        assertNull(DocumentLinks.at(links, 15))
        assertNull(DocumentLinks.at(emptyList(), 3))
    }

    // ------------------------------------------------------------------ where a link leads

    private fun target(address: String?) = DocumentLinks.targetOf(DocLink(0, 0, 0, 1, address))

    @Test
    fun aFileAddressIsAFileToOpen() {
        val t = target("file:///p/style.css") as DocumentLinks.Target.File
        assertEquals("file:///p/style.css", t.uri)
        assertEquals(0, t.line)
        assertEquals(0, t.character)
    }

    @Test
    fun theLineAndColumnAfterAHashAreTheOnesToGoTo() {
        val a = target("file:///p/a.ts#L12,5") as DocumentLinks.Target.File
        assertEquals(listOf("file:///p/a.ts", 11, 4), listOf(a.uri, a.line, a.character))
        val b = target("file:///p/a.ts#12") as DocumentLinks.Target.File
        assertEquals(listOf(11, 0), listOf(b.line, b.character))
        val c = target("file:///p/a.ts#L3:7") as DocumentLinks.Target.File
        assertEquals(listOf("file:///p/a.ts", 2, 6), listOf(c.uri, c.line, c.character))
        val d = target("file:///p/a.ts?x=1#L4C9") as DocumentLinks.Target.File
        assertEquals(listOf("file:///p/a.ts", 3, 8), listOf(d.uri, d.line, d.character))
    }

    @Test
    fun aHashThatIsNotAPlaceIsLeftOutAndTheFileOpensAtItsStart() {
        val t = target("file:///p/a.md#installing") as DocumentLinks.Target.File
        assertEquals(listOf("file:///p/a.md", 0, 0), listOf(t.uri, t.line, t.character))
        assertNull(DocumentLinks.placeIn("section-2"))
        assertNull(DocumentLinks.placeIn(""))
        assertEquals(0 to 0, DocumentLinks.placeIn("L0"))
    }

    @Test
    fun pagesAndMailAddressesAreForTheBrowserAndAnythingElseIsOnlyForCopying() {
        assertEquals("https://example.com/docs", (target("https://example.com/docs") as DocumentLinks.Target.Web).url)
        assertEquals("http://example.com", (target("HTTP://example.com") as DocumentLinks.Target.Web).url)
        assertEquals("mailto:me@example.com", (target(" mailto:me@example.com ") as DocumentLinks.Target.Web).url)
        assertTrue(target("command:editor.action.showReferences") is DocumentLinks.Target.Other)
        assertTrue(target("vscode://file/a") is DocumentLinks.Target.Other)
        assertSame(DocumentLinks.Target.None, target(null))
        assertSame(DocumentLinks.Target.None, target("   "))
    }

    @Test
    fun theCardSaysWhatTheLinkIsAndWhereItLeads() {
        val file = target("file:///p/my%20dir/a.ts#L12")
        assertEquals("File", DocumentLinks.heading(file))
        assertEquals("/p/my dir/a.ts:12", DocumentLinks.shown(file, "words"))
        assertEquals("/p/my dir/a.ts", DocumentLinks.copied(file))
        assertTrue(DocumentLinks.opens(file))
        val web = target("https://example.com")
        assertEquals("Web link", DocumentLinks.heading(web))
        assertEquals("https://example.com", DocumentLinks.shown(web, "words"))
        assertTrue(DocumentLinks.opens(web))
        val other = target("command:x")
        assertEquals("Link", DocumentLinks.heading(other))
        assertEquals("command:x", DocumentLinks.copied(other))
        assertFalse(DocumentLinks.opens(other))
        val none = target(null)
        assertEquals("style.css", DocumentLinks.shown(none, "style.css"))
        assertEquals("", DocumentLinks.copied(none))
        assertFalse(DocumentLinks.opens(none))
    }

    @Test
    fun aFileLinkWithoutALineDoesNotShowOne() {
        assertEquals("/p/style.css", DocumentLinks.shown(target("file:///p/style.css"), "w"))
    }

    @Test
    fun theLimitsAreWhatTheDocumentationSays() {
        assertEquals(2_000, DocumentLinks.MAX_READ)
        assertEquals(200_000, DocumentLinks.MAX_CHARS)
        assertEquals(900L, DocumentLinks.AFTER_TYPING_MS)
        assertEquals(450L, DocumentLinks.FIRST_MS)
    }

    // ------------------------------------------------------------------ the client

    @Test
    fun theClientDeclaresLinksWithTheirWordsAndReadsWhatTheServersCan() {
        val server = ScriptedServer.withCapabilities(emptyMap())
        client(server).initialize()
        @Suppress("UNCHECKED_CAST")
        val caps = server.paramsOf("initialize").single()!!["capabilities"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val document = caps["textDocument"] as Map<String, Any?>
        assertEquals(mapOf("dynamicRegistration" to false, "tooltipSupport" to true), document["documentLink"])
        val plain = client(ScriptedServer.withCapabilities(mapOf("documentLinkProvider" to mapOf("resolveProvider" to false)))).initialize()
        assertTrue(plain.documentLink)
        assertFalse(plain.documentLinkResolve)
        // The page server sends an empty object when it has no resolving; that is still a server with links.
        assertTrue(client(ScriptedServer.withCapabilities(mapOf("documentLinkProvider" to emptyMap<String, Any?>()))).initialize().documentLink)
        val full = client(ScriptedServer.withCapabilities(mapOf("documentLinkProvider" to mapOf("resolveProvider" to true)))).initialize()
        assertTrue(full.documentLink)
        assertTrue(full.documentLinkResolve)
        val none = client(ScriptedServer.withCapabilities(emptyMap())).initialize()
        assertFalse(none.documentLink)
        assertFalse(none.documentLinkResolve)
    }

    @Test
    fun theFileIsAskedForAndEachLinkKnowsItsServer() {
        val server = ScriptedServer.withCapabilities(mapOf("documentLinkProvider" to emptyMap<String, Any?>())) { method, _, _ ->
            if (method == "textDocument/documentLink") listOf(mapOf("range" to range(1, 31, 1, 40), "target" to "file:///p/style.css")) else null
        }
        val c = client(server).also { it.initialize() }
        val links = c.documentLinks("file:///p/a.html")
        assertEquals(1, links.size)
        assertSame(c, links[0].owner)
        assertEquals(
            Json.write(mapOf("textDocument" to mapOf("uri" to "file:///p/a.html"))),
            Json.write(server.paramsOf("textDocument/documentLink").single()),
        )
    }

    @Test
    fun aServerThatCannotDoItIsNotAskedAndOneWithNothingGivesNothing() {
        val none = ScriptedServer.withCapabilities(emptyMap())
        assertTrue(client(none).also { it.initialize() }.documentLinks("file:///p/a.html").isEmpty())
        assertTrue(none.methods("textDocument/documentLink").isEmpty())
        val quiet = ScriptedServer.withCapabilities(mapOf("documentLinkProvider" to emptyMap<String, Any?>()))
        assertTrue(client(quiet).also { it.initialize() }.documentLinks("file:///p/a.html").isEmpty())
    }

    @Test
    fun aServerThatRefusesFailsTheAskAndNothingMore() {
        val server = ScriptedServer.withCapabilities(mapOf("documentLinkProvider" to emptyMap<String, Any?>())) { method, _, nth ->
            if (method == "textDocument/documentLink") {
                if (nth == 0) ScriptedServer.Fail("still reading the project") else listOf(mapOf("range" to range(0, 0, 0, 4), "target" to "file:///a"))
            } else {
                null
            }
        }
        val c = client(server).also { it.initialize() }
        assertTrue(runCatching { c.documentLinks("file:///p/a.html") }.isFailure)
        assertEquals(1, c.documentLinks("file:///p/a.html").size)
    }

    @Test
    fun aLinkWithoutATargetIsAskedForAgainWhenTheServerCanSayAndHandedBackAsItCame() {
        val server = ScriptedServer.withCapabilities(mapOf("documentLinkProvider" to mapOf("resolveProvider" to true))) { method, params, _ ->
            when (method) {
                "textDocument/documentLink" -> listOf(mapOf("range" to range(0, 0, 0, 5), "data" to "token-7"))
                "documentLink/resolve" -> mapOf("range" to params!!["range"], "target" to "file:///p/other.ts#L9", "data" to params["data"])
                else -> null
            }
        }
        val c = client(server).also { it.initialize() }
        val bare = c.documentLinks("file:///p/a.ts").single()
        assertNull(bare.target)
        val resolved = c.resolveDocumentLink(bare)
        assertEquals("file:///p/other.ts#L9", resolved.target)
        assertSame(c, resolved.owner)
        assertEquals("token-7", server.paramsOf("documentLink/resolve").single()!!["data"])
        // A link that already says where it leads is not asked about.
        assertSame(resolved, c.resolveDocumentLink(resolved))
        assertEquals(1, server.methods("documentLink/resolve").size)
    }

    @Test
    fun aServerThatCannotResolveIsNotAskedAndAnEmptyAnswerLeavesTheLinkAsItWas() {
        val plain = ScriptedServer.withCapabilities(mapOf("documentLinkProvider" to emptyMap<String, Any?>())) { method, _, _ ->
            if (method == "textDocument/documentLink") listOf(mapOf("range" to range(0, 0, 0, 5))) else null
        }
        val c = client(plain).also { it.initialize() }
        val bare = c.documentLinks("file:///p/a.ts").single()
        assertSame(bare, c.resolveDocumentLink(bare))
        assertTrue(plain.methods("documentLink/resolve").isEmpty())

        val silent = ScriptedServer.withCapabilities(mapOf("documentLinkProvider" to mapOf("resolveProvider" to true))) { method, _, _ ->
            if (method == "textDocument/documentLink") listOf(mapOf("range" to range(0, 0, 0, 5))) else null
        }
        val d = client(silent).also { it.initialize() }
        val first = d.documentLinks("file:///p/a.ts").single()
        assertSame(first, d.resolveDocumentLink(first))
        assertNotNull(silent.methods("documentLink/resolve").singleOrNull())
    }

    @Test
    fun aServerThatRefusesToResolveFailsOnlyThatAsk() {
        val server = ScriptedServer.withCapabilities(mapOf("documentLinkProvider" to mapOf("resolveProvider" to true))) { method, _, _ ->
            when (method) {
                "textDocument/documentLink" -> listOf(mapOf("range" to range(0, 0, 0, 5)))
                "documentLink/resolve" -> ScriptedServer.Fail("gone")
                else -> null
            }
        }
        val c = client(server).also { it.initialize() }
        val bare = c.documentLinks("file:///p/a.ts").single()
        assertTrue(runCatching { c.resolveDocumentLink(bare) }.isFailure)
    }
}
