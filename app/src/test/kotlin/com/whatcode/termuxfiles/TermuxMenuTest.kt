package com.whatcode.termuxfiles

import com.whatcode.explorer.logic.RowMenu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TermuxMenuTest {

    @Test
    fun oneFileGetsOnlyTheActionsThatFitTermux() {
        val got = TermuxMenu.actionsFor(RowMenu.DEFAULT, 1, 0)
        assertEquals(
            listOf(
                RowMenu.Action.RENAME, RowMenu.Action.COPY, RowMenu.Action.MOVE, RowMenu.Action.DELETE,
                RowMenu.Action.TRASH, RowMenu.Action.PROPERTIES, RowMenu.Action.COPY_PATH,
            ),
            got,
        )
    }

    @Test
    fun oneFolderCanAlsoBeOpenedInTheCodeEditor() {
        val got = TermuxMenu.actionsFor(RowMenu.DEFAULT, 1, 1)
        assertTrue(RowMenu.Action.OPEN_IN_EDITOR in got)
        assertFalse(RowMenu.Action.OPEN_IN_EDITOR in TermuxMenu.actionsFor(RowMenu.DEFAULT, 1, 0))
    }

    @Test
    fun manyThingsGetOnlyTheActionsThatWorkOnMany() {
        val got = TermuxMenu.actionsFor(RowMenu.DEFAULT, 3, 1)
        assertEquals(listOf(RowMenu.Action.COPY, RowMenu.Action.MOVE, RowMenu.Action.DELETE, RowMenu.Action.TRASH), got)
    }

    @Test
    fun hiddenActionsAndTheOrderOfTheSettingAreFollowed() {
        val items = RowMenu.parse("trash,-delete,copy")
        val got = TermuxMenu.actionsFor(items, 1, 0)
        assertEquals(RowMenu.Action.TRASH, got.first())
        assertEquals(RowMenu.Action.COPY, got[1])
        assertFalse(RowMenu.Action.DELETE in got)
    }

    @Test
    fun nothingPickedGivesNoActions() {
        assertTrue(TermuxMenu.actionsFor(RowMenu.DEFAULT, 0, 0).isEmpty())
    }

    @Test
    fun togglingPicksAndDropsAndKeepsTheOrder() {
        var s: Set<String> = emptySet()
        s = TermuxMenu.toggled(s, "/a")
        s = TermuxMenu.toggled(s, "/b")
        s = TermuxMenu.toggled(s, "/c")
        assertEquals(listOf("/a", "/b", "/c"), s.toList())
        s = TermuxMenu.toggled(s, "/b")
        assertEquals(listOf("/a", "/c"), s.toList())
    }

    @Test
    fun theSelectionSurvivesOnlyInTheSameFolderAndOnlyForWhatIsStillThere() {
        val picked = linkedSetOf("/f/a", "/f/b")
        assertEquals(listOf("/f/a"), TermuxMenu.kept(picked, true, setOf("/f/a", "/f/c")).toList())
        assertTrue(TermuxMenu.kept(picked, false, setOf("/f/a", "/f/b")).isEmpty())
    }

    @Test
    fun thingsNamesOneAndCountsMany() {
        assertEquals("x.txt", TermuxMenu.things(listOf("/a/x.txt")))
        assertEquals("2 items", TermuxMenu.things(listOf("/a/x", "/a/y")))
    }
}
