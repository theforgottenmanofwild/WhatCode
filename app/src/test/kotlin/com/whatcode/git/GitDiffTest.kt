package com.whatcode.git

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitDiffTest {

    private val sample = """diff --git a/src/a.txt b/src/a.txt
index 1111111..2222222 100644
--- a/src/a.txt
+++ b/src/a.txt
@@ -1,4 +1,5 @@ fun one()
 keep1
-old2
+new2
+extra
 keep3
 keep4
@@ -20,2 +21,2 @@
-tail old
\ No newline at end of file
+tail new
 end
diff --git a/img.png b/img.png
new file mode 100644
index 0000000..3333333
Binary files /dev/null and b/img.png differ
diff --git a/old name.txt b/new name.txt
similarity index 90%
rename from old name.txt
rename to new name.txt
"""

    @Test
    fun parsesFilesAndHunks() {
        val files = GitDiff.parse(sample)
        assertEquals(3, files.size)
        val a = files[0]
        assertEquals("src/a.txt", a.path)
        assertEquals(2, a.hunks.size)
        assertEquals("fun one()", a.hunks[0].section)
        assertEquals(2, a.hunks[0].addedCount)
        assertEquals(1, a.hunks[0].removedCount)
        val first = a.hunks[0].lines
        assertEquals(' ', first[0].mark)
        assertEquals(1, first[0].oldNo)
        assertEquals(1, first[0].newNo)
        assertEquals(2, first[1].oldNo)
        assertEquals(0, first[1].newNo)
        assertEquals(2, first[2].newNo)
        assertEquals('\\', a.hunks[1].lines[1].mark)
        assertEquals(3, a.added)
    }

    @Test
    fun binaryAndRename() {
        val files = GitDiff.parse(sample)
        assertTrue(files[1].binary)
        assertTrue(files[1].isNew)
        assertNull(files[1].oldPath)
        assertEquals("img.png", files[1].path)
        assertTrue(files[2].isRename)
        assertEquals("old name.txt", files[2].oldPath)
        assertEquals("new name.txt", files[2].path)
    }

    @Test
    fun unquotesPaths() {
        assertEquals("a\tb", GitDiff.unquote("\"a\\tb\""))
        assertEquals("caf\u00e9", GitDiff.unquote("\"caf\\303\\251\""))
        assertEquals("plain", GitDiff.unquote("plain"))
    }

    @Test
    fun hunkHeaderIsRebuilt() {
        val h = GitDiff.parse(sample)[0].hunks[0]
        assertEquals("@@ -1,4 +1,5 @@ fun one()", h.header)
        assertEquals("@@ -3 +3 @@", DiffHunk(3, 1, 3, 1, "", emptyList()).header)
    }

    @Test
    fun hunkPatchHasHeaderAndLines() {
        val f = GitDiff.parse(sample)[0]
        val p = GitDiff.patchForHunk(f, f.hunks[0])
        assertTrue(p.startsWith("diff --git a/src/a.txt b/src/a.txt\nindex"))
        assertTrue(p.contains("\n@@ -1,4 +1,5 @@ fun one()\n keep1\n-old2\n+new2\n+extra\n"))
        assertTrue(p.endsWith(" keep4\n"))
    }

    @Test
    fun linePatchKeepsUnselectedRemovalAsContext() {
        val f = GitDiff.parse(sample)[0]
        val h = f.hunks[0]
        // Select only the added "extra" line (index 3).
        val p = GitDiff.patchForLines(f, h, setOf(3), reverse = false)!!
        assertTrue(p.contains("\n@@ -1,4 +1,5 @@ fun one()\n keep1\n old2\n+extra\n keep3\n keep4\n"))
        assertFalse(p.contains("new2"))
    }

    @Test
    fun linePatchDropsUnselectedAddition() {
        val f = GitDiff.parse(sample)[0]
        val h = f.hunks[0]
        // Select only the removal (index 1).
        val p = GitDiff.patchForLines(f, h, setOf(1), reverse = false)!!
        assertTrue(p.contains("@@ -1,4 +1,3 @@"))
        assertTrue(p.contains("\n keep1\n-old2\n keep3\n"))
        assertFalse(p.contains("+new2"))
    }

    @Test
    fun reversePatchSwapsWhatStays() {
        val f = GitDiff.parse(sample)[0]
        val h = f.hunks[0]
        val p = GitDiff.patchForLines(f, h, setOf(1), reverse = true)!!
        // Unselected additions stay as context, unselected removals are dropped.
        assertTrue(p.contains("\n keep1\n-old2\n new2\n extra\n keep3\n"))
        assertTrue(p.contains("@@ -1,6 +1,5 @@"))
    }

    @Test
    fun nothingSelectedGivesNoPatch() {
        val f = GitDiff.parse(sample)[0]
        assertNull(GitDiff.patchForLines(f, f.hunks[0], setOf(0), reverse = false))
        assertNull(GitDiff.patchForLines(f, f.hunks[0], emptySet(), reverse = false))
    }

    @Test
    fun noNewlineNoteFollowsItsLine() {
        val f = GitDiff.parse(sample)[0]
        val h = f.hunks[1]
        // Only the added line selected: the removal becomes context and keeps its note.
        val p = GitDiff.patchForLines(f, h, setOf(2), reverse = false)!!
        assertTrue(p.contains(" tail old\n\\ No newline at end of file\n+tail new\n end\n"))
    }

    @Test
    fun sideBySidePairsRuns() {
        val h = GitDiff.parse(sample)[0].hunks[0]
        val rows = GitDiff.sideBySide(h)
        assertEquals(5, rows.size)
        assertEquals("old2", rows[1].left!!.text)
        assertEquals("new2", rows[1].right!!.text)
        assertNull(rows[2].left)
        assertEquals("extra", rows[2].right!!.text)
    }

    @Test
    fun inlineChangesMarkWholeWords() {
        val (a, b) = GitDiff.inlineChanges("val total = price * count", "val total = price * quantity")
        assertEquals(1, a.size)
        assertEquals("count", "val total = price * count".substring(a[0].first, a[0].last + 1))
        assertEquals("quantity", "val total = price * quantity".substring(b[0].first, b[0].last + 1))
        val (x, y) = GitDiff.inlineChanges("same", "same")
        assertTrue(x.isEmpty() && y.isEmpty())
    }

    @Test
    fun inlineForHunkSkipsUnrelatedLines() {
        val related = DiffHunk(1, 1, 1, 1, "", listOf(DiffLine('-', "val total = price * count", 1, 0), DiffLine('+', "val total = price * quantity", 0, 1)))
        assertEquals(setOf(0, 1), GitDiff.inlineForHunk(related).keys)
        val h = DiffHunk(1, 1, 1, 1, "", listOf(DiffLine('-', "alpha beta gamma delta", 1, 0), DiffLine('+', "zzz yyy xxx www", 0, 1)))
        assertTrue(GitDiff.inlineForHunk(h).isEmpty())
    }

    @Test
    fun conflictsParseAndResolve() {
        val text = "top\n<<<<<<< HEAD\nours1\nours2\n=======\ntheirs1\n>>>>>>> feature\nmid\n<<<<<<< HEAD\na\n=======\nb\n>>>>>>> feature\nend"
        assertTrue(GitConflicts.hasMarkers(text))
        val parts = GitConflicts.parse(text)
        assertEquals(2, GitConflicts.conflictCount(parts))
        assertEquals("top\nours1\nours2\nmid\na\nend", GitConflicts.resolveAll(text, ConflictChoice.OURS))
        assertEquals("top\ntheirs1\nmid\nb\nend", GitConflicts.resolveAll(text, ConflictChoice.THEIRS))
        assertEquals("top\nours1\nours2\ntheirs1\nmid\nb\nend", GitConflicts.resolveOne(text, 0, ConflictChoice.BOTH).replace("<<<<<<< HEAD\na\n=======\n", "").replace(">>>>>>> feature\n", ""))
        val one = GitConflicts.resolveOne(text, 1, ConflictChoice.THEIRS)
        assertTrue(one.contains("<<<<<<< HEAD\nours1") && one.contains("mid\nb\nend"))
        assertNotNull(parts.firstOrNull { it is ConflictPart.Conflict })
    }

    @Test
    fun conflictWithBase() {
        val text = "<<<<<<< ours\nA\n||||||| base\nB\n=======\nC\n>>>>>>> theirs"
        val c = GitConflicts.parse(text).single() as ConflictPart.Conflict
        assertEquals(listOf("B"), c.base)
        assertEquals("B", GitConflicts.resolveAll(text, ConflictChoice.BASE))
    }

    @Test
    fun unclosedConflictStaysText() {
        val text = "<<<<<<< x\na\n=======\nb"
        assertEquals(0, GitConflicts.conflictCount(GitConflicts.parse(text)))
        assertEquals(text, GitConflicts.resolveAll(text, ConflictChoice.OURS))
    }
}
