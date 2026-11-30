package com.whatcode.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LspTextTest {

    // ------------------------------------------------------------------ names of files

    @Test
    fun aPathBecomesAFileAddressAndComesBack() {
        for (path in listOf("/sdcard/a.kt", "/sdcard/My Project/a b.kt", "/x/100%/y#z?.txt", "/x/é/日本語/😀.kt", "/a/b+c/d~e_f-g.h")) {
            val uri = Lsp.fileUri(path)
            assertTrue(uri, uri.startsWith("file:///"))
            assertTrue(uri, uri.none { it == ' ' || it == '#' || it == '?' || it.code > 127 })
            assertEquals(path, Lsp.pathOf(uri))
        }
    }

    @Test
    fun theSpellingOfAnAddressIsTheUsualOne() {
        assertEquals("file:///sdcard/My%20Project/a.kt", Lsp.fileUri("/sdcard/My Project/a.kt"))
        assertEquals("file:///x/%C3%A9", Lsp.fileUri("/x/é"))
        assertEquals("file:///rel/a.kt", Lsp.fileUri("rel/a.kt"))
    }

    @Test
    fun addressesThatAreNotFilesOrAreDamagedHaveNoPath() {
        assertNull(Lsp.pathOf("https://example.com/a"))
        assertNull(Lsp.pathOf("file:///a%zz"))
        assertNull(Lsp.pathOf("file:///a%4"))
        assertEquals("/a b", Lsp.pathOf("file:///a%20b"))
        assertEquals("/a", Lsp.pathOf("file://host/a"))
    }

    @Test
    fun aFileWithNoPathHasAStableAddressOfItsOwn() {
        val a = Lsp.documentUri("content://x/doc/1", "a.kt")
        assertEquals(a, Lsp.documentUri("content://x/doc/1", "a.kt"))
        assertNotEquals(a, Lsp.documentUri("content://x/doc/2", "a.kt"))
        assertTrue(a, a.startsWith("file:///document/") && a.endsWith("/a.kt"))
    }

    // ------------------------------------------------------------------ lines

    @Test
    fun lineStartsAndLinesAgreeWithPositions() {
        val t = "ab\r\ncd\n\nlast\rx"
        val starts = Lsp.lineStarts(t)
        assertEquals(listOf(0, 4, 7, 8, 13), starts.toList())
        for (i in 0..t.length) {
            // Between the two characters of a carriage return and line feed there is no place.
            if (i > 0 && i < t.length && t[i - 1] == '\r' && t[i] == '\n') continue
            val (line, character) = Lsp.position(t, i)
            assertEquals(line, Lsp.lineOf(starts, i))
            assertEquals(i, Lsp.offsetIn(t, starts, line, character))
        }
    }

    @Test
    fun aPlaceBeyondTheTextOrItsLineIsPutAtTheEnd() {
        val t = "ab\ncd"
        val starts = Lsp.lineStarts(t)
        assertEquals(5, Lsp.offsetIn(t, starts, 9, 0))
        assertEquals(2, Lsp.offsetIn(t, starts, 0, 99))
        assertEquals(0, Lsp.offsetIn(t, starts, -4, 0))
        assertEquals(0, Lsp.lineOf(Lsp.lineStarts(""), 0))
    }

    // ------------------------------------------------------------------ the smallest change

    @Test
    fun sameTextsHaveNoChange() {
        assertNull(Lsp.splice("abc", "abc"))
        assertNull(Lsp.splice("", ""))
    }

    @Test
    fun theChangedStretchIsTheMiddleThatIsNotInBoth() {
        val s = Lsp.splice("hello big world", "hello small world")!!
        assertEquals(6, s.start)
        assertEquals(9, s.end)
        assertEquals("small", s.insert)
    }

    @Test
    fun anInsertionAndADeletionAreFound() {
        val ins = Lsp.splice("ab", "aXb")!!
        assertEquals(1, ins.start)
        assertEquals(1, ins.end)
        assertEquals("X", ins.insert)
        val del = Lsp.splice("aXXb", "ab")!!
        assertEquals(1, del.start)
        assertEquals(3, del.end)
        assertEquals("", del.insert)
    }

    @Test
    fun aRepeatedLetterIsNotCountedTwice() {
        val s = Lsp.splice("aaa", "aaaa")!!
        assertEquals("aaaa", "aaa".substring(0, s.start) + s.insert + "aaa".substring(s.end))
    }

    @Test
    fun theWholeTextCanBeTheChange() {
        val s = Lsp.splice("abc", "xyz")!!
        assertEquals(0, s.start)
        assertEquals(3, s.end)
        assertEquals("xyz", s.insert)
        val empty = Lsp.splice("", "new")!!
        assertEquals(0, empty.start)
        assertEquals(0, empty.end)
    }

    @Test
    fun aLetterOfTwoUnitsIsNeverCutInHalf() {
        // The two emoji share their first unit, so the common start must stop before it.
        val old = "a\uD83D\uDE00b"
        val new = "a\uD83D\uDE01b"
        val s = Lsp.splice(old, new)!!
        assertEquals(1, s.start)
        assertEquals(3, s.end)
        assertEquals("\uD83D\uDE01", s.insert)
        assertEquals(new, old.substring(0, s.start) + s.insert + old.substring(s.end))
    }

    @Test
    fun splicingGivesTheSameTextForManyPairs() {
        val pairs = listOf("" to "", "a" to "", "" to "a", "abcabc" to "abcxabc", "xx" to "x", "aXb" to "aYYb", "line1\nline2\n" to "line1\nnew\nline2\n")
        for ((old, new) in pairs) {
            val s = Lsp.splice(old, new)
            val rebuilt = if (s == null) old else old.substring(0, s.start) + s.insert + old.substring(s.end)
            assertEquals("$old -> $new", new, rebuilt)
        }
    }

    @Test
    fun aPlaceMovesWithTheChange() {
        val s = Lsp.splice("hello big world", "hello small world")!! // 6..9 becomes 5 letters
        assertEquals(3, s.map(3)) // before
        assertEquals(6, s.map(6)) // at the start
        assertEquals(11, s.map(9)) // at the end of what was replaced
        assertEquals(17, s.map(15)) // after
        assertEquals(8, s.map(8)) // inside: stays in what was put in
        assertEquals(1, Lsp.splice("ab", "a")!!.map(2)) // a place after a deletion moves back
    }

    // ------------------------------------------------------------------ edits

    private fun edit(l1: Int, c1: Int, l2: Int, c2: Int, text: String) = RangeEdit(l1, c1, l2, c2, text)

    @Test
    fun editsAreResolvedInTextOrderAndOverlapsAreLeftOut() {
        val text = "one\ntwo\nthree"
        val spans = Lsp.resolve(text, listOf(edit(2, 0, 2, 5, "3"), edit(0, 0, 0, 3, "1"), edit(0, 1, 0, 2, "overlaps")))
        assertEquals(listOf(Triple(0, 3, "1"), Triple(8, 13, "3")), spans)
    }

    @Test
    fun anEditThatEndsBeforeItStartsIsAnInsertion() {
        assertEquals(listOf(Triple(2, 2, "x")), Lsp.resolve("abcd", listOf(edit(0, 2, 0, 1, "x"))))
        assertEquals("abxcd", Lsp.applyEdits("abcd", listOf(edit(0, 2, 0, 1, "x"))))
    }

    @Test
    fun editsMadeInOneTextKeepEachOthersPlaces() {
        assertEquals("1\ntwo\n3", Lsp.applyEdits("one\ntwo\nthree", listOf(edit(2, 0, 2, 5, "3"), edit(0, 0, 0, 3, "1"))))
    }
}
