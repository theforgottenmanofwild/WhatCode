package com.whatcode.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PathFilterTest {

    private fun filter(include: String = "", exclude: String = "") = PathFilter.parse(include, exclude)

    @Test
    fun anEmptyFilterLetsEverythingThrough() {
        val f = filter()
        assertTrue(f.isEmpty)
        assertTrue(f.allowsFile("a/b/c.kt"))
        assertTrue(f.allowsFolder("a/b"))
        assertTrue(PathFilter.NONE.allowsFile("x"))
    }

    @Test
    fun blankBoxesAreEmpty() {
        assertTrue(filter("  ", " , \n ,").isEmpty)
    }

    @Test
    fun aNameGlobMatchesAtAnyDepthAndIgnoresCapitals() {
        val f = filter(include = "*.kt")
        assertTrue(f.allowsFile("A.kt"))
        assertTrue(f.allowsFile("a/b/C.KT"))
        assertFalse(f.allowsFile("a/b.java"))
        assertFalse(f.allowsFile("a/kt"))
    }

    @Test
    fun globsAreSeparatedByCommasAndNewLines() {
        val f = filter(include = "*.kt, *.java\n*.xml")
        assertTrue(f.allowsFile("a.kt"))
        assertTrue(f.allowsFile("a.java"))
        assertTrue(f.allowsFile("a.xml"))
        assertFalse(f.allowsFile("a.md"))
    }

    @Test
    fun bracesAreAChoiceAndTheirCommasDoNotSeparateGlobs() {
        assertEquals(listOf("*.{kt,java}", "docs"), PathFilter.split("*.{kt,java},docs"))
        val f = filter(include = "*.{kt, java}")
        assertTrue(f.allowsFile("a.kt"))
        assertTrue(f.allowsFile("a.java"))
        assertFalse(f.allowsFile("a.xml"))
    }

    @Test
    fun aFolderNameLeavesOutEverythingInsideAtAnyDepth() {
        val f = filter(exclude = "node_modules")
        assertFalse(f.allowsFolder("node_modules"))
        assertFalse(f.allowsFolder("a/node_modules"))
        assertFalse(f.allowsFile("a/node_modules/x/y.js"))
        assertTrue(f.allowsFolder("a"))
        assertTrue(f.allowsFile("a/b.js"))
    }

    @Test
    fun aGlobWithAFolderInItIsCountedFromTheOpenedFolder() {
        val f = filter(exclude = "src/main")
        assertFalse(f.allowsFile("src/main/A.kt"))
        assertTrue(f.allowsFile("lib/src/main/A.kt"))
        assertTrue(f.allowsFile("src/test/A.kt"))
    }

    @Test
    fun aLeadingSlashCountsFromTheOpenedFolderToo() {
        assertFalse(filter(exclude = "/docs").allowsFile("docs/a.md"))
        assertTrue(filter(exclude = "/docs").allowsFile("a/docs/a.md"))
        assertFalse(filter(exclude = "docs").allowsFile("a/docs/a.md"))
    }

    @Test
    fun aLastSlashMeansFoldersOnly() {
        val f = filter(exclude = "build/")
        assertFalse(f.allowsFolder("build"))
        assertFalse(f.allowsFile("a/build/x.txt"))
        assertTrue(f.allowsFile("build")) // a file that happens to be called build
    }

    @Test
    fun aGlobThatNamesAFolderIncludesWhatIsInside() {
        val f = filter(include = "docs")
        assertTrue(f.allowsFile("docs/a.md"))
        assertTrue(f.allowsFile("x/docs/y/z.md"))
        assertFalse(f.allowsFile("src/a.md"))
    }

    @Test
    fun starsDoNotCrossFolders() {
        val f = filter(include = "src/*.kt")
        assertTrue(f.allowsFile("src/A.kt"))
        assertFalse(f.allowsFile("src/a/A.kt"))
    }

    @Test
    fun doubleStarsCrossAnyNumberOfFolders() {
        val f = filter(include = "src/**/test/*.kt")
        assertTrue(f.allowsFile("src/test/A.kt"))
        assertTrue(f.allowsFile("src/a/b/test/A.kt"))
        assertFalse(f.allowsFile("src/test/sub/A.kt"))
        assertFalse(f.allowsFile("lib/test/A.kt"))
        assertTrue(filter(include = "**/foo.txt").allowsFile("foo.txt"))
        assertTrue(filter(include = "**/foo.txt").allowsFile("a/b/foo.txt"))
        assertTrue(filter(include = "src/**").allowsFile("src/a/b.txt"))
        assertFalse(filter(include = "src/**").allowsFile("lib/b.txt"))
    }

    @Test
    fun questionMarkAndSetsMatchOneCharacter() {
        val q = filter(include = "file?.txt")
        assertTrue(q.allowsFile("file1.txt"))
        assertFalse(q.allowsFile("file10.txt"))
        val set = filter(include = "[ab]*.kt")
        assertTrue(set.allowsFile("Alpha.kt"))
        assertTrue(set.allowsFile("beta.kt"))
        assertFalse(set.allowsFile("gamma.kt"))
        val not = filter(include = "[!a]*.kt")
        assertFalse(not.allowsFile("alpha.kt"))
        assertTrue(not.allowsFile("beta.kt"))
    }

    @Test
    fun otherCharactersAreTakenAsTheyAre() {
        val f = filter(include = "a+b(1).txt")
        assertTrue(f.allowsFile("a+b(1).txt"))
        assertFalse(f.allowsFile("aab(1).txt"))
        assertTrue(filter(include = "a{b").allowsFile("a{b"))
        assertTrue(filter(include = "x[y").allowsFile("x[y"))
    }

    @Test
    fun leavingOutBeatsIncluding() {
        val f = filter(include = "*.kt", exclude = "test")
        assertTrue(f.allowsFile("main/A.kt"))
        assertFalse(f.allowsFile("test/A.kt"))
        assertFalse(f.allowsFile("main/A.java"))
    }

    @Test
    fun includingDoesNotStopAFolderFromBeingEntered() {
        // The files in it still have to be looked at to see whether their names are included.
        assertTrue(filter(include = "*.kt").allowsFolder("a/b"))
    }

    @Test
    fun aGlobThatCannotBeReadIsReported() {
        for (bad in listOf("//", "[z-a]")) {
            try {
                filter(include = bad)
                fail("accepted $bad")
            } catch (e: PathFilterException) {
                assertTrue(e.message!!.contains(bad))
            }
        }
    }
}
