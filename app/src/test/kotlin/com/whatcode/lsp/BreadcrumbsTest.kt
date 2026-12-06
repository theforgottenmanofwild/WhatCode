package com.whatcode.lsp

import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The path to the cursor from a language server's outline: how an answer is read (a tree of symbols and a flat list),
 * how the tree of stretches is worked out, which entry holds an offset, how the tree moves with the typing, what a
 * path looks like, and the client's side against scripted servers.
 */
class BreadcrumbsTest {

    private val open = CopyOnWriteArrayList<LspConnection>()

    @After
    fun tearDown() = open.forEach { runCatching { it.close() } }

    private fun client(server: ScriptedServer): LspClient {
        val c = server.connect()
        open.add(c)
        return LspClient(c)
    }

    private fun pos(line: Int, ch: Int) = mapOf("line" to line, "character" to ch)
    private fun range(a: Int, b: Int, c: Int, d: Int) = mapOf("start" to pos(a, b), "end" to pos(c, d))

    /** A symbol of the tree form. */
    private fun doc(name: String, kind: Int, from: Int, to: Int, vararg children: Any?) = mapOf(
        "name" to name, "kind" to kind, "range" to range(from, 0, to, 1), "selectionRange" to range(from, 6, from, 6 + name.length),
        "children" to children.toList(),
    )

    // A class with two methods, one of which keeps a local variable, and a function after it.
    private val text = "class Foo {\n  run() {\n    const count = 1\n    go()\n  }\n  stop() {\n  }\n}\nfunction bar() {\n  inner()\n}\n"

    private val answer = listOf(
        doc("Foo", 5, 0, 7, doc("run", 6, 1, 4, doc("count", 14, 2, 2)), doc("stop", 6, 5, 6)),
        doc("bar", 12, 8, 10),
    )

    private fun tree(answer: Any? = this.answer) = Breadcrumbs.tree(Lsp.scopeSymbols(answer), text)

    private fun names(t: ScopeTree, at: Int) = Breadcrumbs.names(t, t.chain(at))

    private fun at(line: Int, ch: Int = 0) = Lsp.offset(text, line, ch)

    // ------------------------------------------------------------------ reading the answer

    @Test
    fun aTreeOfSymbolsIsReadWithTheStretchOfEach() {
        val read = Lsp.scopeSymbols(answer)
        assertEquals(listOf("Foo", "run", "count", "stop", "bar"), read.map { it.name })
        assertEquals(listOf(0, 1, 2, 5, 8), read.map { it.startLine })
        assertEquals(listOf(7, 4, 2, 6, 10), read.map { it.endLine })
        assertEquals(listOf(6, 6, 6, 6, 6), read.map { it.nameCharacter })
    }

    @Test
    fun aFlatListIsReadWithTheStretchOfEachAndTheNameAtItsStart() {
        val flat = listOf(
            mapOf("name" to "Foo", "kind" to 5, "location" to mapOf("uri" to "file:///a.ts", "range" to range(0, 0, 7, 1))),
            mapOf("name" to "run", "kind" to 6, "containerName" to "Foo", "location" to mapOf("uri" to "file:///a.ts", "range" to range(1, 2, 4, 3))),
            mapOf("name" to "other", "kind" to 12, "location" to mapOf("uri" to "file:///b.ts", "range" to range(0, 0, 1, 0))),
        )
        val read = Lsp.scopeSymbols(flat, "file:///a.ts")
        assertEquals(listOf("Foo", "run"), read.map { it.name })
        assertEquals(1 to 2, read[1].nameLine to read[1].nameCharacter)
        // Without an address to compare with, every entry is read.
        assertEquals(3, Lsp.scopeSymbols(flat).size)
    }

    @Test
    fun anEntryWithoutANameOrAStretchOrThatIsNoObjectIsLeftOut() {
        val bad = listOf(mapOf("kind" to 5, "range" to range(0, 0, 1, 0)), mapOf("name" to "x", "kind" to 5), "text", null, mapOf("name" to "ok", "range" to range(0, 0, 1, 0)))
        assertEquals(listOf("ok"), Lsp.scopeSymbols(bad).map { it.name })
        assertTrue(Lsp.scopeSymbols(null).isEmpty())
        assertTrue(Lsp.scopeSymbols("nothing").isEmpty())
    }

    @Test
    fun noMoreThanTheLimitAreRead() {
        val many = List(Breadcrumbs.MAX_READ + 50) { doc("f$it", 12, it, it + 1) }
        assertEquals(Breadcrumbs.MAX_READ, Lsp.scopeSymbols(many).size)
    }

    // ------------------------------------------------------------------ the tree

    @Test
    fun theEntriesAreInTheOrderOfTheFileAndTheOuterOneComesFirstWhereTwoStartTogether() {
        val t = Breadcrumbs.tree(
            Lsp.scopeSymbols(listOf(doc("inner", 12, 0, 1), doc("outer", 5, 0, 7))),
            text,
        )
        assertEquals(listOf("outer", "inner"), t.crumbs.map { it.name })
        assertEquals(listOf(-1, 0), t.parents.toList())
    }

    @Test
    fun theNestingIsWorkedOutFromTheStretchesSoAFlatListGivesTheSameTree() {
        val flat = Lsp.scopeSymbols(
            listOf(
                mapOf("name" to "bar", "kind" to 12, "location" to mapOf("uri" to "u", "range" to range(8, 0, 10, 1))),
                mapOf("name" to "Foo", "kind" to 5, "location" to mapOf("uri" to "u", "range" to range(0, 0, 7, 1))),
                mapOf("name" to "stop", "kind" to 6, "location" to mapOf("uri" to "u", "range" to range(5, 2, 6, 3))),
                mapOf("name" to "run", "kind" to 6, "location" to mapOf("uri" to "u", "range" to range(1, 2, 4, 3))),
            ),
        )
        val t = Breadcrumbs.tree(flat, text)
        assertEquals(listOf("Foo", "run", "stop", "bar"), t.crumbs.map { it.name })
        assertEquals(listOf(-1, 0, 0, -1), t.parents.toList())
    }

    @Test
    fun aLocalVariableInAFunctionIsLeftOutButATopLevelOneAndOneThatHoldsSomethingStay() {
        val t = Breadcrumbs.tree(
            Lsp.scopeSymbols(
                listOf(
                    doc("TOP", 14, 0, 0),
                    doc("run", 12, 1, 6, doc("count", 13, 2, 2), doc("handler", 14, 3, 5, doc("cb", 12, 4, 4))),
                    doc("Foo", 5, 7, 7, doc("field", 8, 7, 7)),
                ),
            ),
            text,
        )
        assertEquals(listOf("TOP", "run", "handler", "cb", "Foo", "field"), t.crumbs.map { it.name })
    }

    @Test
    fun anEntryWithNoNameIsLeftOutAndALongOneIsShownShort() {
        val t = Breadcrumbs.tree(Lsp.scopeSymbols(listOf(doc("  ", 12, 0, 1), doc("a\n  b", 12, 2, 3))), text)
        assertEquals(listOf("a b"), t.crumbs.map { it.name })
        assertEquals("a b", Breadcrumbs.shown(t.crumbs[0].name))
        val long = Breadcrumbs.shown("x".repeat(200))
        assertEquals(80, long.length)
        assertTrue(long.endsWith("\u2026"))
    }

    @Test
    fun aPlaceOutsideTheTextIsPutAtItsEndAndTheNameStaysInsideItsStretch() {
        val t = Breadcrumbs.tree(Lsp.scopeSymbols(listOf(doc("late", 12, 500, 600))), text)
        val c = t.crumbs.single()
        assertEquals(text.length, c.from)
        assertEquals(text.length, c.to)
        assertTrue(c.nameAt in c.from..c.to)
    }

    // ------------------------------------------------------------------ what holds the cursor

    @Test
    fun theCursorInAMethodIsInTheClassAndTheMethod() {
        val t = tree()
        assertEquals(listOf("Foo", "run"), names(t, at(3, 4)))
        assertEquals(listOf("Foo", "stop"), names(t, at(6, 1)))
        assertEquals(listOf("bar"), names(t, at(9, 2)))
    }

    @Test
    fun theCursorInAClassButNotInAMethodIsInTheClassOnly() {
        // The blank-ish first line of the class and its closing line.
        assertEquals(listOf("Foo"), names(tree(), at(0, 3)))
        assertEquals(listOf("Foo"), names(tree(), at(7, 0)))
    }

    @Test
    fun theLocalVariableIsNotInThePath() {
        assertEquals(listOf("Foo", "run"), names(tree(), at(2, 10)))
    }

    @Test
    fun anOffsetRightAtTheEndOfAnEntryIsStillInIt() {
        val t = tree()
        val end = t.crumbs.first { it.name == "bar" }.to
        assertEquals(listOf("bar"), names(t, end))
    }

    @Test
    fun aPlaceOutsideEverythingHasNoPathAndAnEmptyTreeHasNone() {
        val t = Breadcrumbs.tree(Lsp.scopeSymbols(listOf(doc("bar", 12, 8, 10))), text)
        assertTrue(t.chain(at(0, 3)).isEmpty())
        assertEquals(-1, t.innermost(0))
        assertTrue(ScopeTree(emptyList()).chain(3).isEmpty())
        assertTrue(Breadcrumbs.tree(emptyList(), text).isEmpty)
    }

    @Test
    fun theEntriesBesideOneAreTheOnesRightInsideItsParent() {
        val t = tree()
        val run = t.crumbs.indexOfFirst { it.name == "run" }
        val beside = t.children(t.parents[run]).map { t.crumbs[it].name }
        assertEquals(listOf("run", "stop"), beside)
        assertEquals(listOf("Foo", "bar"), t.children(-1).map { t.crumbs[it].name })
    }

    // ------------------------------------------------------------------ moving with the typing

    @Test
    fun anEntryAfterTheChangeMovesWithItAndOneBeforeStays() {
        val t = tree()
        val bar = t.crumbs.first { it.name == "bar" }
        val foo = t.crumbs.first { it.name == "Foo" }
        // Two characters are typed at the very start of the file.
        val moved = Breadcrumbs.shifted(t, 0, 0, 2)
        assertEquals(bar.from + 2, moved.crumbs.first { it.name == "bar" }.from)
        assertEquals(foo.from + 2, moved.crumbs.first { it.name == "Foo" }.from)
        // Typing in bar leaves the class where it is.
        val after = Breadcrumbs.shifted(t, bar.from + 3, 0, 5)
        assertEquals(foo.to, after.crumbs.first { it.name == "Foo" }.to)
    }

    @Test
    fun anEntryThatHoldsTheChangeKeepsItsStartAndGrows() {
        val t = tree()
        val run = t.crumbs.first { it.name == "run" }
        val stop = t.crumbs.first { it.name == "stop" }
        val typed = Breadcrumbs.shifted(t, run.from + 12, 0, 4)
        val r = typed.crumbs.first { it.name == "run" }
        assertEquals(run.from, r.from)
        assertEquals(run.to + 4, r.to)
        assertEquals(stop.from + 4, typed.crumbs.first { it.name == "stop" }.from)
        // The class holds it too, and the path at a place after the typing is still right.
        assertEquals(listOf("Foo", "run"), names(typed, run.from + 14))
        // Deleting inside shrinks it.
        assertEquals(run.to - 3, Breadcrumbs.shifted(t, run.from + 12, 3, 0).crumbs.first { it.name == "run" }.to)
    }

    @Test
    fun anEntryTheChangeCutsAcrossIsLeftOut() {
        val t = tree()
        val run = t.crumbs.first { it.name == "run" }
        val cut = Breadcrumbs.shifted(t, run.to - 2, 5, 0)
        assertFalse(cut.crumbs.any { it.name == "run" })
        assertTrue(cut.crumbs.any { it.name == "Foo" })
    }

    @Test
    fun typingRightAfterTheEndOfAnEntryLeavesItAlone() {
        val t = tree()
        val bar = t.crumbs.first { it.name == "bar" }
        val after = Breadcrumbs.shifted(t, bar.to, 0, 3)
        assertEquals(bar.to, after.crumbs.first { it.name == "bar" }.to)
    }

    @Test
    fun theNameOfAnEntryThatHoldsTheChangeMovesOnlyWhenTheChangeIsBeforeIt() {
        val t = tree()
        val run = t.crumbs.first { it.name == "run" }
        assertEquals(run.nameAt, Breadcrumbs.shifted(t, run.nameAt + 5, 0, 1).crumbs.first { it.name == "run" }.nameAt)
        assertEquals(run.nameAt + 1, Breadcrumbs.shifted(t, run.from, 0, 1).crumbs.first { it.name == "run" }.nameAt)
    }

    // ------------------------------------------------------------------ what is written

    @Test
    fun thePathIsJoinedAndTheOuterNamesGoWhenItIsTooLong() {
        assertEquals("", Breadcrumbs.label(emptyList()))
        assertEquals("Foo \u203A run", Breadcrumbs.label(listOf("Foo", "run")))
        assertEquals("\u2026 \u203A run", Breadcrumbs.label(listOf("Foo", "run"), max = 7))
        val long = Breadcrumbs.label(listOf("x".repeat(100)))
        assertEquals(Breadcrumbs.LABEL_MAX, long.length)
        assertTrue(long.endsWith("\u2026"))
    }

    @Test
    fun theLimitsAreWhatTheDocumentationSays() {
        assertEquals(200_000, Breadcrumbs.MAX_CHARS)
        assertEquals(40, Breadcrumbs.LABEL_MAX)
    }

    // ------------------------------------------------------------------ the client

    @Test
    fun aServerWithAnOutlineIsAskedAndTheStretchesComeBack() {
        val server = ScriptedServer.withCapabilities(mapOf("documentSymbolProvider" to true)) { method, _, _ ->
            if (method == "textDocument/documentSymbol") answer else null
        }
        val c = client(server).also { it.initialize() }
        assertEquals(listOf("Foo", "run", "count", "stop", "bar"), c.scopeSymbols("file:///p/a.ts").map { it.name })
        assertEquals(
            Json.write(mapOf("textDocument" to mapOf("uri" to "file:///p/a.ts"))),
            Json.write(server.paramsOf("textDocument/documentSymbol").single()),
        )
    }

    @Test
    fun aServerWithoutAnOutlineIsNotAskedAndOneWithNothingGivesNothing() {
        val none = ScriptedServer.withCapabilities(emptyMap())
        assertTrue(client(none).also { it.initialize() }.scopeSymbols("file:///p/a.ts").isEmpty())
        assertTrue(none.methods("textDocument/documentSymbol").isEmpty())
        val quiet = ScriptedServer.withCapabilities(mapOf("documentSymbolProvider" to true))
        assertTrue(client(quiet).also { it.initialize() }.scopeSymbols("file:///p/a.ts").isEmpty())
    }

    @Test
    fun aServerThatRefusesFailsTheAskAndNothingMore() {
        val server = ScriptedServer.withCapabilities(mapOf("documentSymbolProvider" to true)) { method, _, nth ->
            if (method == "textDocument/documentSymbol") {
                if (nth == 0) ScriptedServer.Fail("still reading the project") else answer
            } else {
                null
            }
        }
        val c = client(server).also { it.initialize() }
        assertTrue(runCatching { c.scopeSymbols("file:///p/a.ts") }.isFailure)
        assertEquals(5, c.scopeSymbols("file:///p/a.ts").size)
    }
}
