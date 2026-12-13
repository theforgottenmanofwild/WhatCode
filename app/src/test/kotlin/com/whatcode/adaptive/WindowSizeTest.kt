package com.whatcode.adaptive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowSizeTest {

    @Test
    fun widthsFallInTheThreeClasses() {
        assertEquals(WindowClass.COMPACT, WindowSize.classOf(411))
        assertEquals(WindowClass.COMPACT, WindowSize.classOf(599))
        assertEquals(WindowClass.MEDIUM, WindowSize.classOf(600))
        assertEquals(WindowClass.MEDIUM, WindowSize.classOf(839))
        assertEquals(WindowClass.EXPANDED, WindowSize.classOf(840))
    }

    @Test
    fun aSecondTabNeedsAMediumWindow() {
        assertFalse(WindowSize.canSplit(599))
        assertTrue(WindowSize.canSplit(600))
    }

    @Test
    fun theSidebarDocksOnlyOnAnExpandedWindowThatAllowsIt() {
        assertTrue(WindowSize.docksSidebar(840, allowed = true))
        assertFalse(WindowSize.docksSidebar(839, allowed = true))
        assertFalse(WindowSize.docksSidebar(1280, allowed = false))
    }

    @Test
    fun theDockIsNeverTooNarrowOrTooWide() {
        assertEquals(300, WindowSize.dockWidthDp(840))
        assertEquals(336, WindowSize.dockWidthDp(1200))
        assertEquals(380, WindowSize.dockWidthDp(2000))
    }

    @Test
    fun theDockLeavesRoomForTheEditor() {
        for (w in 840..2400 step 20) assertTrue(w - WindowSize.dockWidthDp(w) >= 520)
    }

    @Test
    fun settingsKeepAReadableColumnFrom760() {
        assertFalse(WindowSize.readableColumn(759))
        assertTrue(WindowSize.readableColumn(760))
    }
}
