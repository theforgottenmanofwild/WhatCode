package com.whatcode.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The search for a symbol in the whole project without Android: reading the answer of `workspace/symbol`, joining the
 * answers of several servers, putting them in the order a person wants, and the words written in a list.
 */
class WorkspaceSymbolsTest {

    private fun sym(name: String, kind: Int = 12, uri: String = "file:///p/a.ts", line: Int = 0, container: String? = null, deprecated: Boolean = false) =
        WorkspaceSymbol(name, container, kind, uri, line, 0, deprecated)

    private fun names(list: List<WorkspaceSymbol>) = list.map { it.name }

    // ------------------------------------------------------------------ reading the answer

    @Test
    fun aSymbolInformationIsReadWithItsPlaceKindAndContainer() {
        val sent = mapOf(
            "name" to "save", "kind" to 6, "containerName" to "User",
            "location" to mapOf("uri" to "file:///p/user.ts", "range" to mapOf("start" to mapOf("line" to 4, "character" to 2), "end" to mapOf("line" to 4, "character" to 6))),
        )
        val s = Lsp.workspaceSymbols(listOf(sent)).single()
        assertEquals("save", s.name)
        assertEquals("User", s.container)
        assertEquals(6, s.kind)
        assertEquals("file:///p/user.ts", s.uri)
        assertEquals(4, s.line); assertEquals(2, s.character)
        assertTrue(s.placed)
        assertFalse(s.deprecated)
        assertSame(sent, s.raw)
    }

    @Test
    fun aSymbolWithOnlyAFileIsKeptAndSaysItsPlaceIsNotKnown() {
        val s = Lsp.workspaceSymbols(listOf(mapOf("name" to "X", "kind" to 5, "location" to mapOf("uri" to "file:///p/x.ts")))).single()
        assertEquals(-1, s.line)
        assertFalse(s.placed)
    }

    @Test
    fun theDeprecatedTagAndTheOldDeprecatedFlagBothMarkASymbol() {
        val loc = mapOf("uri" to "file:///p/a.ts")
        val tagged = mapOf("name" to "a", "kind" to 12, "location" to loc, "tags" to listOf(1))
        val flagged = mapOf("name" to "b", "kind" to 12, "location" to loc, "deprecated" to true)
        val plain = mapOf("name" to "c", "kind" to 12, "location" to loc)
        assertEquals(listOf(true, true, false), Lsp.workspaceSymbols(listOf(tagged, flagged, plain)).map { it.deprecated })
    }

    @Test
    fun entriesThatAreNoSymbolAreLeftOutAndAnAnswerThatIsNoListIsQuiet() {
        val loc = mapOf("uri" to "file:///p/a.ts")
        val out = Lsp.workspaceSymbols(
            listOf("text", 5, mapOf("kind" to 5, "location" to loc), mapOf("name" to "", "location" to loc), mapOf("name" to "n"), mapOf("name" to "ok", "location" to loc)),
        )
        assertEquals(listOf("ok"), names(out))
        assertTrue(Lsp.workspaceSymbols(null).isEmpty())
        assertTrue(Lsp.workspaceSymbols("nope").isEmpty())
        assertTrue(Lsp.workspaceSymbols(emptyList<Any>()).isEmpty())
    }

    @Test
    fun aServerThatSendsTheWholeProjectIsCut() {
        val loc = mapOf("uri" to "file:///p/a.ts")
        val many = List(WorkspaceSymbols.MAX_READ + 50) { mapOf("name" to "n$it", "kind" to 12, "location" to loc) }
        assertEquals(WorkspaceSymbols.MAX_READ, Lsp.workspaceSymbols(many).size)
    }

    // ------------------------------------------------------------------ joining

    @Test
    fun aSymbolTwoServersSentIsListedOnceFromTheFirst() {
        val first = sym("Foo", 5, line = 1)
        val again = sym("Foo", 5, line = 1)
        val other = sym("Foo", 5, line = 9)
        val joined = WorkspaceSymbols.join(listOf(listOf(first), listOf(again, other)))
        assertEquals(2, joined.size)
        assertSame(first, joined[0])
        assertEquals(9, joined[1].line)
    }

    // ------------------------------------------------------------------ order

    @Test
    fun theSameNameComesFirstThenTheSameInOtherCapitalsThenTheStartThenTheRest() {
        val list = listOf(sym("myUser"), sym("UserList"), sym("user"), sym("User"))
        assertEquals(listOf("User", "user", "UserList", "myUser"), names(WorkspaceSymbols.rank(list, "User", null, 10)))
    }

    @Test
    fun lettersInOrderFindACamelCaseNameAndAServersOddMatchIsKeptAtTheEnd() {
        val list = listOf(sym("somethingElse"), sym("getTextCursor"))
        val ranked = WorkspaceSymbols.rank(list, "gtc", null, 10)
        // A server may match in a way this does not know: nothing is thrown away, only put last.
        assertEquals(listOf("getTextCursor", "somethingElse"), names(ranked))
    }

    @Test
    fun aTypeComesBeforeAFunctionBeforeAFieldOfTheSameFit() {
        val list = listOf(sym("Parse", 8), sym("Parse", 12), sym("Parse", 5))
        assertEquals(listOf(5, 12, 8), WorkspaceSymbols.rank(list, "Parse", null, 10).map { it.kind })
    }

    @Test
    fun aDeprecatedSymbolIsAfterOneThatIsNot() {
        val list = listOf(sym("run", deprecated = true), sym("run", uri = "file:///p/b.ts"))
        val ranked = WorkspaceSymbols.rank(list, "run", null, 10)
        assertEquals(listOf(false, true), ranked.map { it.deprecated })
    }

    @Test
    fun theFileBeingEditedComesFirstAmongEquals() {
        val list = listOf(sym("load", uri = "file:///p/a.ts"), sym("load", uri = "file:///p/b.ts"))
        assertEquals("file:///p/b.ts", WorkspaceSymbols.rank(list, "load", "file:///p/b.ts", 10).first().uri)
        assertEquals("file:///p/a.ts", WorkspaceSymbols.rank(list, "load", null, 10).first().uri)
    }

    @Test
    fun aDottedQueryNamesWhereTheSymbolIsAndOnlyMovesItUp() {
        val list = listOf(sym("save", 6, container = "Order"), sym("save", 6, container = "User"))
        assertEquals(listOf("User", "Order"), WorkspaceSymbols.rank(list, "User.save", null, 10).map { it.container })
        // A word that fits no container takes nothing away.
        assertEquals(2, WorkspaceSymbols.rank(list, "Nothing.save", null, 10).size)
        // The folder of the file counts as where it is, too.
        val byFile = listOf(sym("main", uri = "file:///p/web/app.ts"), sym("main", uri = "file:///p/api/app.ts"))
        assertEquals("file:///p/api/app.ts", WorkspaceSymbols.rank(byFile, "api main", null, 10).first().uri)
    }

    @Test
    fun theKindsThatAreNotWantedAreLeftOutAndTheListIsCutAtTheLimit() {
        val list = listOf(sym("aa", 13), sym("ab", 5), sym("ac", 12), sym("ad", 8))
        val only = WorkspaceSymbols.rank(list, "a", null, 10) { WorkspaceSymbols.isDeclaration(it) }
        assertEquals(listOf("ab", "ac"), names(only))
        assertEquals(2, WorkspaceSymbols.rank(list, "a", null, 2).size)
        assertTrue(WorkspaceSymbols.rank(list, "a", null, 0).isEmpty())
        assertTrue(WorkspaceSymbols.rank(list, "a", null, -3).isEmpty())
    }

    @Test
    fun aBlankQueryIsOrderedByKindAndNameSoItDoesNotDependOnHowTheServersListed() {
        val list = listOf(sym("b", 5, line = 3), sym("a", 5, line = 9))
        // The order is the same however the servers listed them.
        assertEquals(listOf("a", "b"), names(WorkspaceSymbols.rank(list, "  ", null, 10)))
        assertEquals(listOf("a", "b"), names(WorkspaceSymbols.rank(list.reversed(), "", null, 10)))
    }

    // ------------------------------------------------------------------ words

    @Test
    fun everyKindOfTheProtocolHasAName() {
        for (k in 1..26) assertTrue("kind $k", WorkspaceSymbols.kindName(k) != null)
        assertNull(WorkspaceSymbols.kindName(0))
        assertNull(WorkspaceSymbols.kindName(27))
        assertEquals("enum member", WorkspaceSymbols.kindName(22))
    }

    @Test
    fun theDeclarationKindsAreTheTypesAndTheCallableThings() {
        for (k in listOf(2, 3, 4, 5, 6, 9, 10, 11, 12, 23)) assertTrue("kind $k", WorkspaceSymbols.isDeclaration(k))
        for (k in listOf(7, 8, 13, 14, 15, 22)) assertFalse("kind $k", WorkspaceSymbols.isDeclaration(k))
    }

    @Test
    fun aPathIsWrittenFromTheProjectFolderOrByItsLastParts() {
        assertEquals("src/a.ts", WorkspaceSymbols.relativePath("file:///p/src/a.ts", "/p"))
        assertEquals("src/a.ts", WorkspaceSymbols.relativePath("file:///p/src/a.ts", "/p/"))
        // The folder must be a whole parent: /pp is not inside /p.
        assertEquals("pp/src/a.ts", WorkspaceSymbols.relativePath("file:///pp/src/a.ts", "/p"))
        assertEquals("\u2026/b/c/d.ts", WorkspaceSymbols.relativePath("file:///a/b/c/d.ts", null))
        assertEquals("a.ts", WorkspaceSymbols.relativePath("file:///a.ts", ""))
        assertEquals("untitled:1", WorkspaceSymbols.relativePath("untitled:1", "/p"))
    }

    @Test
    fun aRowHasItsNameAndKindThenItsContainerAndPlace() {
        val s = sym("save", 6, uri = "file:///p/src/user.ts", line = 11, container = "User")
        assertEquals("save  \u00B7  method", WorkspaceSymbols.title(s))
        assertEquals("User  \u00B7  src/user.ts:12", WorkspaceSymbols.where(s, "/p"))
        assertEquals("save  \u00B7  method\nUser  \u00B7  src/user.ts:12", WorkspaceSymbols.label(s, "/p"))
        // No container, an unknown kind and a place that is not known yet are all left out of the words.
        val bare = WorkspaceSymbol("X", null, 0, "file:///p/x.ts", -1, 0)
        assertEquals("X", WorkspaceSymbols.title(bare))
        assertEquals("x.ts", WorkspaceSymbols.where(bare, "/p"))
    }

    @Test
    fun aReasonIsOneShortLineAndTheNoProjectTraceIsPutInWords() {
        val trace = "<syntax> TypeScript Server Error (6.0.3)\nNo Project.\nError: No Project.\n    at Object.ThrowNoProject (typescript.js:1:1)"
        assertEquals("The server has not loaded this project yet. Try again in a moment.", WorkspaceSymbols.explain(trace))
        assertEquals("still reading", WorkspaceSymbols.explain("\n  still reading  \nmore"))
        assertEquals(120, WorkspaceSymbols.explain("x".repeat(500)).length)
        assertEquals("The server did not answer.", WorkspaceSymbols.explain(null))
        assertEquals("The server did not answer.", WorkspaceSymbols.explain("  \n "))
    }
}
