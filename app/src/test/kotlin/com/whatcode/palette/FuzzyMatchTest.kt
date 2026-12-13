package com.whatcode.palette

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FuzzyMatchTest {

    private fun score(query: String, title: String) = FuzzyMatch.score(query, title)

    @Test
    fun lettersInOrderFindTheTitle() {
        assertNotNull(score("gtl", "Go to line"))
        assertNotNull(score("save", "Save as"))
    }

    @Test
    fun lettersOutOfOrderDoNot() {
        assertNull(score("eg", "Go"))
    }

    @Test
    fun aMissingLetterDoesNotFit() {
        assertNull(score("saz", "Save"))
    }

    @Test
    fun aLetterIsNotUsedTwice() {
        assertNull(score("aa", "a"))
        assertNotNull(score("aa", "aXa"))
    }

    @Test
    fun aQueryLongerThanTheTitleDoesNotFit() {
        assertNull(score("abc", "ab"))
    }

    @Test
    fun caseDoesNotMatter() {
        assertEquals(score("save", "save"), score("SAVE", "Save"))
    }

    @Test
    fun anEmptyQueryFitsAnything() {
        assertEquals(0, score("", "Anything"))
        assertEquals(0, score("  ", "Anything"))
    }

    @Test
    fun everyWordOfTheQueryHasToBeFound() {
        assertNotNull(score("go line", "Go to line"))
        assertNull(score("go zzz", "Go to line"))
    }

    @Test
    fun theWordsMayComeInAnyOrder() {
        assertNotNull(score("line go", "Go to line"))
    }

    @Test
    fun lettersSideBySideBeatLettersApart() {
        assertTrue(score("ab", "xab")!! > score("ab", "xaxb")!!)
    }

    @Test
    fun theStartOfAWordBeatsTheMiddleOfOne() {
        assertTrue(score("sa", "Save")!! > score("sa", "Insert a")!!)
        assertTrue(score("t", "Go-to")!! > score("t", "Got")!!)
    }

    @Test
    fun aTitleWithOnlyScatteredLettersStillFits() {
        assertNotNull(score("ntl", "New terminal tab"))
    }
}
