package com.whatcode.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The call hierarchy and the type hierarchy without Android: reading the answers, the tree that grows as it is opened and
 * its guards against loops and depth, the cut of a long list, and the words written for each entry.
 */
class HierarchyTest {

    private fun item(name: String, line: Int = 0, uri: String = "file:///p/a.ts", kind: Int = 12, detail: String? = null) =
        HierarchyItem(name, detail, kind, uri, line, 2, false, mapOf("name" to name))

    private fun edges(vararg items: HierarchyItem) = items.map { HierarchyEdge(it) }

    private fun names(rows: List<HierarchyTree.Row>) = rows.map { if (it.more > 0) "+${it.more}" else it.node.item.name }

    private fun tree(maxDepth: Int = 8, maxChildren: Int = 100) =
        HierarchyTree(item("main"), HierarchyWay.CALLERS, maxDepth, maxChildren)

    // ------------------------------------------------------------------ reading the answers

    @Test
    fun anEntryIsReadWithTheStartOfItsNameAndWhatTheServerSentIsKept() {
        val sent = mapOf(
            "name" to "run", "kind" to 6, "detail" to "Runner", "uri" to "file:///p/r.ts", "tags" to listOf(1),
            "range" to mapOf("start" to mapOf("line" to 3, "character" to 0), "end" to mapOf("line" to 9, "character" to 1)),
            "selectionRange" to mapOf("start" to mapOf("line" to 3, "character" to 9), "end" to mapOf("line" to 3, "character" to 12)),
            "data" to mapOf("id" to 7),
        )
        val i = Lsp.hierarchyItems(listOf(sent)).single()
        assertEquals("run", i.name)
        assertEquals("Runner", i.detail)
        assertEquals(6, i.kind)
        assertEquals(3, i.line)
        assertEquals(9, i.character)
        assertTrue(i.deprecated)
        assertSame(sent, i.raw)
    }

    @Test
    fun anEntryWithNoSelectionRangeIsPlacedAtTheStartOfItsRange() {
        val sent = mapOf("name" to "A", "kind" to 5, "uri" to "file:///p/a.ts", "range" to mapOf("start" to mapOf("line" to 8, "character" to 1)))
        val i = Lsp.hierarchyItems(listOf(sent)).single()
        assertEquals(8, i.line)
        assertEquals(1, i.character)
        assertFalse(i.deprecated)
    }

    @Test
    fun whatIsNoEntryIsLeftOutAndNoAnswerIsNoEntries() {
        val good = mapOf("name" to "A", "kind" to 5, "uri" to "file:///p/a.ts")
        val out = Lsp.hierarchyItems(listOf(good, mapOf("kind" to 5, "uri" to "file:///p/b.ts"), mapOf("name" to "", "uri" to "file:///p"), mapOf("name" to "C"), "text", null))
        assertEquals(listOf("A"), out.map { it.name })
        assertTrue(Lsp.hierarchyItems(null).isEmpty())
        assertTrue(Lsp.hierarchyItems("no").isEmpty())
        assertTrue(Lsp.hierarchyItems(emptyList<Any?>()).isEmpty())
    }

    @Test
    fun noMoreThanTheLimitIsRead() {
        val many = (0 until Hierarchies.MAX_READ + 50).map { mapOf("name" to "n$it", "kind" to 12, "uri" to "file:///p/a.ts") }
        assertEquals(Hierarchies.MAX_READ, Lsp.hierarchyItems(many).size)
    }

    @Test
    fun theCallersAreReadFromFromAndWhatIsCalledFromToWithTheNumberOfCalls() {
        fun entry(name: String) = mapOf("name" to name, "kind" to 12, "uri" to "file:///p/a.ts")
        val ranges = listOf(mapOf("start" to mapOf("line" to 1, "character" to 1)), mapOf("start" to mapOf("line" to 5, "character" to 1)))
        val answer = listOf(
            mapOf("from" to entry("caller"), "to" to entry("wrong"), "fromRanges" to ranges),
            mapOf("from" to entry("other"), "to" to entry("callee")),
        )
        val incoming = Lsp.callEdges(answer, incoming = true)
        assertEquals(listOf("caller", "other"), incoming.map { it.item.name })
        assertEquals(listOf(2, 0), incoming.map { it.calls })
        assertEquals(listOf("wrong", "callee"), Lsp.callEdges(answer, incoming = false).map { it.item.name })
        assertTrue(Lsp.callEdges(null, incoming = true).isEmpty())
        // An entry that names no place or no side is left out, not a failure.
        assertTrue(Lsp.callEdges(listOf(mapOf("to" to entry("x")), "no"), incoming = true).isEmpty())
    }

    // ------------------------------------------------------------------ the tree

    @Test
    fun theTreeStartsWithOneOpenEntryAndNothingBelowIt() {
        val t = tree()
        assertEquals(listOf("main"), names(t.rows()))
        assertTrue(t.root.expanded)
        assertEquals(0, t.root.depth)
    }

    @Test
    fun aTapAsksTheServerOnceAndThenOnlyOpensAndClosesWhatIsKnown() {
        val t = tree()
        t.start()
        assertEquals(HierarchyNode.State.LOADING, t.root.state)
        t.loaded(t.root, edges(item("a", 1), item("b", 2)))
        assertEquals(listOf("main", "a", "b"), names(t.rows()))
        val a = t.root.children[0]
        assertEquals(HierarchyTree.Toggle.LOAD, t.toggle(a))
        assertEquals(HierarchyNode.State.LOADING, a.state)
        // Tapped again while the server is being asked: nothing happens.
        assertEquals(HierarchyTree.Toggle.NOTHING, t.toggle(a))
        t.loaded(a, edges(item("c", 3)))
        assertEquals(listOf("main", "a", "c", "b"), names(t.rows()))
        assertEquals(HierarchyTree.Toggle.CHANGED, t.toggle(a))
        assertEquals(listOf("main", "a", "b"), names(t.rows()))
        assertEquals(HierarchyTree.Toggle.CHANGED, t.toggle(a))
        assertEquals(listOf("main", "a", "c", "b"), names(t.rows()))
    }

    @Test
    fun anEntryThatLoopsBackToOneAboveItIsShownButNeverOpened() {
        val t = tree()
        t.loaded(t.root, edges(item("a", 1)))
        val a = t.root.children[0]
        t.toggle(a)
        // a is called by main, which is the entry at the top: the loop is cut there.
        t.loaded(a, edges(item("main"), item("b", 5)))
        val again = a.children[0]
        assertTrue(again.recursive)
        assertFalse(a.children[1].recursive)
        assertFalse(t.canOpen(again))
        assertEquals(HierarchyTree.Toggle.NOTHING, t.toggle(again))
        assertEquals(HierarchyNode.State.UNLOADED, again.state)
    }

    @Test
    fun aFunctionThatCallsItselfIsRecursiveAtOnce() {
        val t = tree()
        t.loaded(t.root, edges(item("main"), item("main", line = 9)))
        // The same name at another place is another thing.
        assertEquals(listOf(true, false), t.root.children.map { it.recursive })
    }

    @Test
    fun nothingIsOpenedBelowTheDeepestLevel() {
        val t = tree(maxDepth = 2)
        t.loaded(t.root, edges(item("a", 1)))
        val a = t.root.children[0]
        t.toggle(a)
        t.loaded(a, edges(item("b", 2)))
        val b = a.children[0]
        assertEquals(2, b.depth)
        assertFalse(t.canOpen(b))
        assertEquals(HierarchyTree.Toggle.NOTHING, t.toggle(b))
        assertEquals("\u22EF", Hierarchies.marker(t, b))
    }

    @Test
    fun aLongAnswerKeepsTheFirstEntriesAndCountsTheRest() {
        val t = tree(maxChildren = 3)
        t.loaded(t.root, edges(*(1..10).map { item("n$it", it) }.toTypedArray()))
        assertEquals(listOf("main", "n1", "n2", "n3", "+7"), names(t.rows()))
        assertEquals(7, t.root.more)
        // Closed, it lists none of that.
        t.toggle(t.root)
        assertEquals(listOf("main"), names(t.rows()))
    }

    @Test
    fun aShortAnswerHasNoNoteOfMore() {
        val t = tree(maxChildren = 3)
        t.loaded(t.root, edges(item("a", 1), item("b", 2), item("c", 3)))
        assertEquals(0, t.root.more)
        assertEquals(listOf("main", "a", "b", "c"), names(t.rows()))
    }

    @Test
    fun aFailureIsWrittenOnTheEntryAndATapAsksAgain() {
        val t = tree()
        t.loaded(t.root, edges(item("a", 1)))
        val a = t.root.children[0]
        t.toggle(a)
        t.failed(a, "The server took too long")
        assertEquals(HierarchyNode.State.FAILED, a.state)
        assertEquals("!", Hierarchies.marker(t, a))
        assertTrue(Hierarchies.where(a, null, 8).contains("The server took too long"))
        assertTrue(Hierarchies.where(a, null, 8).contains("Tap to try again"))
        assertEquals(HierarchyTree.Toggle.LOAD, t.toggle(a))
        assertNull(a.failure)
        t.loaded(a, edges(item("c", 3)))
        assertEquals(listOf("main", "a", "c"), names(t.rows()))
    }

    @Test
    fun anEntryWithNothingBelowItIsMarkedAsAnEndAndNotAsOpenable() {
        val t = tree()
        t.loaded(t.root, edges(item("a", 1)))
        val a = t.root.children[0]
        assertEquals("\u25B8", Hierarchies.marker(t, a))
        t.toggle(a)
        assertEquals("\u2026", Hierarchies.marker(t, a))
        t.loaded(a, emptyList())
        assertEquals("\u2022", Hierarchies.marker(t, a))
        assertEquals("\u25BE", Hierarchies.marker(t, t.root))
        t.toggle(t.root)
        assertEquals("\u25B8", Hierarchies.marker(t, t.root))
    }

    @Test
    fun aGuardAlsoHoldsForALongChainOfDistinctEntries() {
        val t = tree(maxDepth = 5)
        var at = t.root
        var opened = 0
        while (t.canOpen(at)) {
            t.toggle(at)
            t.loaded(at, edges(item("n$opened", opened + 1)))
            at = at.children[0]
            opened++
        }
        assertEquals(5, opened)
        assertEquals(6, t.rows().size)
    }

    // ------------------------------------------------------------------ the words

    @Test
    fun theTwoLinesNameTheEntryWhatItIsAndWhereItIs() {
        val t = tree()
        val node = HierarchyNode(item("save", line = 11, uri = "file:///p/src/user.ts", kind = 6, detail = "(user: User): void"), t.root, calls = 3)
        assertEquals("save  \u00B7  method", Hierarchies.title(node.item))
        assertEquals("(user: User): void  \u00B7  src/user.ts:12  \u00B7  3 calls", Hierarchies.where(node, "/p", 8))
    }

    @Test
    fun oneCallIsNotCountedAndALongDetailIsCutToItsFirstLine() {
        val t = tree()
        val node = HierarchyNode(item("f", line = 0, uri = "file:///p/a.ts", detail = "x".repeat(200) + "\nsecond"), t.root, calls = 1)
        val line = Hierarchies.where(node, "/p", 8)
        assertFalse(line.contains("call"))
        assertFalse(line.contains("second"))
        assertTrue(line.length < 130)
    }

    @Test
    fun anEntryThatRepeatsOrIsTooDeepSaysWhy() {
        val t = tree(maxDepth = 1)
        t.loaded(t.root, edges(item("main"), item("b", 3)))
        val loop = t.root.children[0]
        val deep = t.root.children[1]
        assertTrue(Hierarchies.where(loop, null, 1).contains("already above"))
        assertTrue(Hierarchies.where(deep, null, 1).contains("1 levels is as far as it goes"))
        assertEquals("\u21BB", Hierarchies.marker(t, loop))
    }

    @Test
    fun aFailureIsPutInFewPlainWords() {
        assertEquals("The server took too long", Hierarchies.explain(LspException("The server did not answer callHierarchy/incomingCalls in time.")))
        assertEquals("The server did not answer", Hierarchies.explain(IllegalStateException()))
        assertEquals("No project loaded", Hierarchies.explain(LspException("No project loaded\nat somewhere")))
        assertTrue(Hierarchies.explain(LspException("x".repeat(500))).length <= 100)
    }

    @Test
    fun theNoteAboutTheRestSaysHowManyAndWhereToChangeIt() {
        assertTrue(Hierarchies.moreNote(7).startsWith("7 more not listed"))
        assertTrue(Hierarchies.nothingHere(false).contains("function"))
        assertTrue(Hierarchies.nothingHere(true).contains("class"))
    }

    @Test
    fun theDirectionsSayWhatAnEmptyTreeMeans() {
        assertEquals("Nothing calls this.", HierarchyWay.CALLERS.nothing)
        assertEquals("This calls nothing.", HierarchyWay.CALLEES.nothing)
        assertEquals(4, HierarchyWay.values().map { it.label }.toSet().size)
    }
}
