package com.whatcode.palette

import org.junit.Assert.assertEquals
import org.junit.Test

class MenuGroupsTest {

    @Test
    fun commandsOfTheMenuGoToTheirPart() {
        assertEquals(MenuGroups.FILE, MenuGroups.of("menu.save"))
        assertEquals(MenuGroups.RUN, MenuGroups.of("menu.diffsaved"))
        assertEquals(MenuGroups.VIEW, MenuGroups.of("menu.settings"))
    }

    @Test
    fun languageServerAndDebuggerEntriesAreCode() {
        assertEquals(MenuGroups.CODE, MenuGroups.of("menu.lsp.Format"))
        assertEquals(MenuGroups.CODE, MenuGroups.of("menu.debug.start"))
    }
}
