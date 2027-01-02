package com.whatcode.explorer.logic

import com.whatcode.explorer.logic.RowMenu.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RowMenuTest {

    @Test
    fun nothingSavedIsEveryActionShownInTheUsualOrder() {
        assertEquals(RowMenu.DEFAULT, RowMenu.parse(null))
        assertEquals(RowMenu.DEFAULT, RowMenu.parse(""))
        assertEquals(Action.values().toList(), RowMenu.DEFAULT.map { it.action })
        assertTrue(RowMenu.DEFAULT.all { it.shown })
    }

    @Test
    fun theOrderAndHiddenActionsAreReadBack() {
        val items = RowMenu.parse("delete,-share,rename")
        assertEquals(listOf(Action.DELETE, Action.SHARE, Action.RENAME), items.take(3).map { it.action })
        assertFalse(items[1].shown)
        // Actions the text does not name go at the end, shown.
        assertEquals(Action.values().size, items.size)
        assertTrue(items.drop(3).all { it.shown })
        assertEquals(items, RowMenu.parse(RowMenu.write(items)))
    }

    @Test
    fun unknownAndRepeatedIdsAreDropped() {
        val items = RowMenu.parse("copy,teleport,copy,-copy, move")
        assertEquals(listOf(Action.COPY, Action.MOVE), items.take(2).map { it.action })
        assertTrue(items[0].shown)
        assertFalse(RowMenu.isValid("copy,teleport"))
        assertFalse(RowMenu.isValid("copy,-copy"))
        assertTrue(RowMenu.isValid("copy,-move"))
        assertFalse(RowMenu.isValid(""))
    }

    @Test
    fun movingUpAndDownStopsAtTheEnds() {
        val items = RowMenu.DEFAULT
        assertEquals(Action.COPY, RowMenu.moved(items, 1, -1)[0].action)
        assertEquals(items, RowMenu.moved(items, 0, -1))
        assertEquals(items, RowMenu.moved(items, items.lastIndex, 1))
        assertEquals(Action.RENAME, RowMenu.moved(items, 0, 1)[1].action)
    }

    @Test
    fun aSelectionOfManyOnlyGetsWhatWorksOnMany() {
        val all = RowMenu.DEFAULT
        assertEquals(listOf(Action.COPY, Action.MOVE, Action.DELETE, Action.TRASH, Action.SHARE, Action.COMPRESS_ZIP, Action.COMPRESS_7Z, Action.COMPRESS), RowMenu.actionsFor(all, 3, 0))
        assertEquals(listOf(Action.COPY, Action.MOVE, Action.DELETE, Action.TRASH, Action.COMPRESS_ZIP, Action.COMPRESS_7Z, Action.COMPRESS), RowMenu.actionsFor(all, 3, 1))
        assertEquals(emptyList<Action>(), RowMenu.actionsFor(all, 0, 0))
    }

    @Test
    fun compressHasOneEntryForZipOneFor7zAndOneThatAsks() {
        assertEquals("Compress to *.zip", Action.COMPRESS_ZIP.label)
        assertEquals("Compress to *.7z", Action.COMPRESS_7Z.label)
        assertEquals("Compress\u2026", Action.COMPRESS.label)
        // The three sit together, in this order, for a file, a folder and a selection.
        val order = listOf(Action.COMPRESS_ZIP, Action.COMPRESS_7Z, Action.COMPRESS)
        for ((count, folders) in listOf(1 to 0, 1 to 1, 3 to 0, 3 to 2)) {
            assertEquals(order, RowMenu.actionsFor(RowMenu.DEFAULT, count, folders).filter { it in order })
        }
        // A menu saved before the two new entries existed still reads, and gets them at the end, shown.
        val old = RowMenu.parse("rename,compress,copy")
        assertEquals(listOf(Action.RENAME, Action.COMPRESS, Action.COPY), old.take(3).map { it.action })
        assertTrue(old.first { it.action == Action.COMPRESS_ZIP }.shown)
        assertTrue(old.first { it.action == Action.COMPRESS_7Z }.shown)
    }

    @Test
    fun oneFolderHasNoShareOrOpenWith() {
        val folder = RowMenu.actionsFor(RowMenu.DEFAULT, 1, 1)
        assertFalse(Action.SHARE in folder)
        assertFalse(Action.OPEN_WITH in folder)
        assertFalse(Action.APK_INFO in folder)
        assertFalse(Action.BROWSE_CONTENTS in folder)
        assertTrue(Action.PROPERTIES in folder)
        // "Open in code editor" is for folders only.
        assertTrue(Action.OPEN_IN_EDITOR in folder)
        assertEquals(Action.values().filter { !it.apkOnly && !it.archiveOnly && !it.pieceOnly && it.forFiles }, RowMenu.actionsFor(RowMenu.DEFAULT, 1, 0))
        assertEquals(Action.values().filter { !it.apkOnly && !it.pieceOnly && it.forFiles }, RowMenu.actionsFor(RowMenu.DEFAULT, 1, 0, isApk = false, isArchive = true))
        assertEquals(Action.values().filter { !it.pieceOnly && it.forFiles }, RowMenu.actionsFor(RowMenu.DEFAULT, 1, 0, isApk = true))
    }

    @Test
    fun openInCodeEditorIsOnlyForOneFolderAndAnOldSavedMenuGetsItAtTheEnd() {
        assertEquals("Open in code editor", Action.OPEN_IN_EDITOR.label)
        assertFalse(Action.OPEN_IN_EDITOR in RowMenu.actionsFor(RowMenu.DEFAULT, 1, 0))
        assertFalse(Action.OPEN_IN_EDITOR in RowMenu.actionsFor(RowMenu.DEFAULT, 3, 3))
        val old = RowMenu.parse("rename,copy")
        assertTrue(old.first { it.action == Action.OPEN_IN_EDITOR }.shown)
        assertEquals(Action.OPEN_IN_EDITOR, RowMenu.parse(RowMenu.write(RowMenu.DEFAULT)).first { it.action == Action.OPEN_IN_EDITOR }.action)
    }

    @Test
    fun deleteAndMoveToTrashAreSeparateActionsThatCanBeHiddenApart() {
        assertEquals("Delete", Action.DELETE.label)
        assertEquals("Move to Trash", Action.TRASH.label)
        val noDelete = RowMenu.actionsFor(RowMenu.parse("-delete"), 1, 0)
        assertFalse(Action.DELETE in noDelete)
        assertTrue(Action.TRASH in noDelete)
        val noTrash = RowMenu.actionsFor(RowMenu.parse("-trash"), 2, 0)
        assertTrue(Action.DELETE in noTrash)
        assertFalse(Action.TRASH in noTrash)
        // Both work on a selection of many.
        assertTrue(Action.DELETE in RowMenu.actionsFor(RowMenu.DEFAULT, 3, 1))
        assertTrue(Action.TRASH in RowMenu.actionsFor(RowMenu.DEFAULT, 3, 1))
    }

    @Test
    fun hiddenActionsAreLeftOut() {
        val items = RowMenu.parse("-rename,-delete")
        val actions = RowMenu.actionsFor(items, 1, 0)
        assertFalse(Action.RENAME in actions)
        assertFalse(Action.DELETE in actions)
        assertEquals(Action.COPY, actions.first())
    }
}
