package com.whatcode.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmulatorModesTest {

    @Test
    fun alternateScreenKeepsTheMainOneAndTheCursor() {
        val t = Term().feed("main text${CSI}2;3H")
        t.feed("${CSI}?1049h")
        assertTrue(t.em.altActive)
        assertTrue(t.text.all { it.isEmpty() })
        t.feed("ALT")
        assertEquals("ALT", t.row(1).trim())
        t.feed("${CSI}?1049l")
        assertFalse(t.em.altActive)
        assertEquals("main text", t.row(0))
        assertEquals(2, t.em.cursorX)
        assertEquals(1, t.em.cursorY)
    }

    @Test
    fun alternateScreenIsClearedEachTimeWith1049() {
        val t = Term().feed("${CSI}?1049hold${CSI}?1049l${CSI}?1049h")
        assertTrue(t.text.all { it.isEmpty() })
    }

    @Test
    fun modes47And1047SwitchScreens() {
        val t = Term().feed("a${CSI}?47hb${CSI}?47l")
        assertEquals("a", t.row(0))
        val u = Term().feed("a${CSI}?1047hb${CSI}?1047l")
        assertEquals("a", u.row(0))
    }

    @Test
    fun theAlternateScreenHasNoScrollback() {
        val t = Term(rows = 3).feed("${CSI}?1049h")
        for (i in 1..10) t.feed("x$i\r\n")
        assertEquals(0, t.em.historySize)
        t.feed("${CSI}?1049l")
        assertEquals(0, t.em.historySize)
    }

    @Test
    fun scrollingInTheAlternateScreenLeavesTheMainScrollbackAlone() {
        val t = Term(rows = 2)
        for (i in 1..4) t.feed("m$i\r\n")
        val before = t.em.historySize
        t.feed("${CSI}?1049h")
        for (i in 1..5) t.feed("a$i\r\n")
        t.feed("${CSI}?1049l")
        assertEquals(before, t.em.historySize)
    }

    @Test
    fun switchesForInputModes() {
        val t = Term()
        t.feed("${CSI}?1h${ESC}=${CSI}?2004h${CSI}?1004h")
        assertTrue(t.em.appCursorKeys)
        assertTrue(t.em.appKeypad)
        assertTrue(t.em.bracketedPaste)
        assertTrue(t.em.focusReporting)
        t.feed("${CSI}?1l${ESC}>${CSI}?2004l${CSI}?1004l")
        assertFalse(t.em.appCursorKeys)
        assertFalse(t.em.appKeypad)
        assertFalse(t.em.bracketedPaste)
        assertFalse(t.em.focusReporting)
    }

    @Test
    fun severalModesInOneSequence() {
        val t = Term().feed("${CSI}?1;2004;25l")
        assertFalse(t.em.cursorVisible)
        t.feed("${CSI}?1;2004;25h")
        assertTrue(t.em.cursorVisible)
        assertTrue(t.em.appCursorKeys)
        assertTrue(t.em.bracketedPaste)
    }

    @Test
    fun mouseModesAndEncodings() {
        val t = Term()
        assertEquals(0, t.em.mouseTracking)
        t.feed("${CSI}?1000h")
        assertEquals(1000, t.em.mouseTracking)
        t.feed("${CSI}?1002h${CSI}?1006h")
        assertEquals(1002, t.em.mouseTracking)
        assertTrue(t.em.mouseSgr)
        t.feed("${CSI}?1003h")
        assertEquals(1003, t.em.mouseTracking)
        t.feed("${CSI}?1002l")
        assertEquals(1003, t.em.mouseTracking)
        t.feed("${CSI}?1003l${CSI}?1006l")
        assertEquals(0, t.em.mouseTracking)
        assertFalse(t.em.mouseSgr)
    }

    @Test
    fun cursorVisibilityAndStyle() {
        val t = Term()
        assertTrue(t.em.cursorVisible)
        t.feed("${CSI}?25l")
        assertFalse(t.em.cursorVisible)
        t.feed("${CSI}5 q")
        assertEquals(CursorShape.BAR, t.em.cursorShape)
        assertEquals(true, t.em.cursorBlinks)
        t.feed("${CSI}4 q")
        assertEquals(CursorShape.UNDERLINE, t.em.cursorShape)
        assertEquals(false, t.em.cursorBlinks)
        t.feed("${CSI}2 q")
        assertEquals(CursorShape.BLOCK, t.em.cursorShape)
        t.feed("${CSI}0 q")
        assertNull(t.em.cursorBlinks)
    }

    @Test
    fun reportsTheCursorPosition() {
        val t = Term().feed("${CSI}3;7H${CSI}6n")
        assertEquals("${CSI}3;7R", t.replies())
        t.feed("${CSI}?6n")
        assertEquals("${CSI}?3;7R", t.replies())
    }

    @Test
    fun cursorPositionReportsCountFromTheRegionInOriginMode() {
        val t = Term().feed("${CSI}3;5r${CSI}?6h${CSI}2;4H${CSI}6n")
        assertEquals("${CSI}2;4R", t.replies())
    }

    @Test
    fun answersStatusAndDeviceQuestions() {
        val t = Term().feed("${CSI}5n")
        assertEquals("${CSI}0n", t.replies())
        t.feed("${CSI}c")
        assertTrue(t.replies().startsWith("${CSI}?"))
        t.feed("${CSI}0c")
        assertTrue(t.replies().endsWith("c"))
        t.feed("${CSI}>c")
        assertTrue(t.replies().startsWith("${CSI}>"))
        t.feed("${ESC}Z")
        assertTrue(t.replies().startsWith("${CSI}?"))
    }

    @Test
    fun answersWindowSizeQuestions() {
        val t = Term(cols = 30, rows = 10)
        t.feed("${CSI}18t")
        assertEquals("${CSI}8;10;30t", t.replies())
        t.feed("${CSI}19t")
        assertEquals("${CSI}9;10;30t", t.replies())
        t.feed("${CSI}14t")
        assertEquals("", t.replies())
        t.em.cellWidthPx = 8
        t.em.cellHeightPx = 16
        t.feed("${CSI}14t")
        assertEquals("${CSI}4;160;240t", t.replies())
        t.feed("${CSI}16t")
        assertEquals("${CSI}6;16;8t", t.replies())
    }

    @Test
    fun answersModeQuestions() {
        val t = Term().feed("${CSI}?2004h")
        t.feed("${CSI}?2004\$p")
        assertEquals("${CSI}?2004;1\$y", t.replies())
        t.feed("${CSI}?1000\$p")
        assertEquals("${CSI}?1000;2\$y", t.replies())
        t.feed("${CSI}?9999\$p")
        assertEquals("${CSI}?9999;0\$y", t.replies())
    }

    @Test
    fun answersColourQuestions() {
        val t = Term()
        t.em.defaultBackground = 0x102030
        t.em.defaultForeground = 0xA0B0C0
        t.feed("${ESC}]11;?\u0007")
        assertEquals("${ESC}]11;rgb:1010/2020/3030${ESC}\\", t.replies())
        t.feed("${ESC}]10;?${ESC}\\")
        assertEquals("${ESC}]10;rgb:a0a0/b0b0/c0c0${ESC}\\", t.replies())
        t.feed("${ESC}]4;1;?\u0007")
        assertTrue(t.replies().startsWith("${ESC}]4;1;rgb:"))
    }

    @Test
    fun theTitleEndsWithBellOrStringTerminator() {
        val titles = ArrayList<String>()
        val t = Term()
        t.em.onTitleChanged = { titles.add(it) }
        t.feed("${ESC}]0;first\u0007${ESC}]2;sécond${ESC}\\x")
        assertEquals(listOf("first", "sécond"), titles)
        assertEquals("sécond", t.em.title)
        assertEquals("x", t.row(0))
    }

    @Test
    fun theIconNameDoesNotChangeTheTitle() {
        val t = Term().feed("${ESC}]2;real\u0007${ESC}]1;icon\u0007")
        assertEquals("real", t.em.title)
    }

    @Test
    fun aTitleSplitAcrossReads() {
        val t = Term()
        t.feed("${ESC}]0;par")
        t.feed("tial")
        t.feed(" title\u0007ok")
        assertEquals("partial title", t.em.title)
        assertEquals("ok", t.row(0))
    }

    @Test
    fun theWorkingDirectoryIsKept() {
        val t = Term().feed("${ESC}]7;file://host/data/home\u0007")
        assertEquals("file://host/data/home", t.em.workingDirectory)
    }

    @Test
    fun linksAreAttachedToTheCellsTheyCover() {
        val t = Term().feed("a${ESC}]8;;https://example.com/x?a=1;b=2${ESC}\\link${ESC}]8;;${ESC}\\b")
        val line = t.em.screenLine(0)
        assertEquals(0, line.linkAt(0))
        val id = line.linkAt(1)
        assertTrue(id > 0)
        assertEquals(id, line.linkAt(4))
        assertEquals("https://example.com/x?a=1;b=2", t.em.linkUrl(id))
        assertEquals(0, line.linkAt(5))
        assertEquals("alinkb", t.row(0))
    }

    @Test
    fun theSameAddressKeepsItsNumber() {
        val t = Term().feed("${ESC}]8;;http://a\u0007x${ESC}]8;;\u0007${ESC}]8;;http://a\u0007y")
        assertEquals(t.em.screenLine(0).linkAt(0), t.em.screenLine(0).linkAt(1))
    }

    @Test
    fun deviceControlStringsAreSkipped() {
        val t = Term().feed("a${ESC}P1\$r0 q${ESC}\\b${ESC}Pq#0;2;0;0;0${ESC}\\c")
        assertEquals("abc", t.row(0))
    }

    @Test
    fun otherStringsAreSkippedToo() {
        val t = Term().feed("a${ESC}_Gf=24;AAAA${ESC}\\b${ESC}^private${ESC}\\c${ESC}Xsos${ESC}\\d")
        assertEquals("abcd", t.row(0))
    }

    @Test
    fun aSkippedStringSplitAcrossReads() {
        val t = Term()
        t.feed("a${ESC}Pabc")
        t.feed("def${ESC}")
        t.feed("\\b")
        assertEquals("ab", t.row(0))
    }

    @Test
    fun aSequenceSplitAcrossReadsWorksLikeOneRead() {
        val whole = "${CSI}38;2;1;2;3mx${CSI}2;5Hy"
        for (cut in 1 until whole.length) {
            val t = Term()
            t.feed(whole.substring(0, cut))
            t.feed(whole.substring(cut))
            assertEquals("cut at $cut", TermColor.rgb(1, 2, 3), t.cell(0, 0).fg)
            assertEquals("cut at $cut", 'y', t.row(1)[4])
        }
    }

    @Test
    fun everyByteOnItsOwn() {
        val text = "é漢${CSI}31m😀${CSI}0mz${ESC}]0;t\u0007"
        val t = Term()
        for (b in text.toByteArray()) t.feedBytes(b.toInt() and 0xFF)
        assertEquals("é漢😀z", t.row(0))
        assertEquals("t", t.em.title)
    }

    @Test
    fun aBrokenUtf8SequenceGivesTheReplacementCharacter() {
        val t = Term().feedBytes(0xE6, 0x41, 0xFF, 0x42, 0xC0, 0xAF)
        assertEquals("\uFFFDA\uFFFDB\uFFFD\uFFFD", t.row(0))
    }

    @Test
    fun softResetPutsTheModesBackButKeepsTheScreen() {
        val t = Term().feed("hello${CSI}?1h${CSI}?25l${CSI}3;5r${CSI}31m${CSI}!p")
        assertFalse(t.em.appCursorKeys)
        assertTrue(t.em.cursorVisible)
        assertEquals("hello", t.row(0))
        t.feed("x")
        assertEquals(0, t.cell(5, 0).fg)
    }

    @Test
    fun partialSequencesDoNotLeakIntoText() {
        val t = Term().feed("${CSI}?9999;1;2;3;4;5;6;7;8;9;10;11;12;13;14;15;16;17;18;19;20;21;22;23;24;25;26;27;28;29;30;31;32;33;34;35h" + "ok")
        assertEquals("ok", t.row(0))
    }
}

class EmulatorWideTest {

    @Test
    fun aWideCharacterTakesTwoCells() {
        val t = Term().feed("漢a")
        assertEquals(0x6F22, t.cell(0, 0).cp)
        assertTrue(t.cell(0, 0).has(Attr.WIDE))
        assertTrue(t.cell(1, 0).has(Attr.WIDE_TAIL))
        assertEquals('a'.code, t.cell(2, 0).cp)
        assertEquals("漢a", t.row(0))
        assertEquals(3, t.em.cursorX)
    }

    @Test
    fun aWideCharacterThatDoesNotFitMovesToTheNextRow() {
        val t = Term(cols = 5).feed("abcd漢")
        assertEquals("abcd", t.row(0))
        assertEquals("漢", t.row(1))
        assertTrue(t.em.screenLine(0).wrapped)
    }

    @Test
    fun overwritingHalfAWideCharacterClearsTheOtherHalf() {
        val t = Term().feed("漢${CSI}1Gx")
        assertEquals("x", t.row(0).trim())
        assertFalse(t.cell(1, 0).has(Attr.WIDE_TAIL))
        val u = Term().feed("漢${CSI}2Gx")
        assertEquals(" x", u.row(0))
        assertFalse(u.cell(0, 0).has(Attr.WIDE))
    }

    @Test
    fun erasingHalfAWideCharacterBlanksItWhole() {
        val t = Term().feed("a漢b${CSI}1;3H${CSI}K")
        assertEquals("a", t.row(0))
    }

    @Test
    fun deletingCharactersNextToAWideOne() {
        val t = Term(cols = 8).feed("ab漢cd${CSI}1;4H${CSI}P")
        assertEquals("ab", t.row(0).substring(0, 2))
        assertFalse(t.cell(2, 0).has(Attr.WIDE))
    }

    @Test
    fun combiningMarksJoinTheCharacterBefore() {
        val t = Term().feed("e\u0301x")
        assertEquals("e\u0301", t.cell(0, 0).text)
        assertEquals('x'.code, t.cell(1, 0).cp)
        assertEquals(2, t.em.cursorX)
    }

    @Test
    fun aCombiningMarkAtTheEdgeJoinsTheLastCell() {
        val t = Term(cols = 3).feed("abc\u0301")
        assertEquals("c\u0301", t.cell(2, 0).text)
    }

    @Test
    fun aCombiningMarkAfterAWideCharacterJoinsTheWholeCharacter() {
        val t = Term().feed("漢\u0301")
        assertEquals("漢\u0301", t.cell(0, 0).text)
    }

    @Test
    fun emojiAreWide() {
        val t = Term().feed("😀a")
        assertTrue(t.cell(0, 0).has(Attr.WIDE))
        assertEquals('a'.code, t.cell(2, 0).cp)
    }

    @Test
    fun theWidthTable() {
        assertEquals(1, CharWidth.of('a'.code))
        assertEquals(2, CharWidth.of('漢'.code))
        assertEquals(2, CharWidth.of('한'.code))
        assertEquals(2, CharWidth.of(0xFF21))
        assertEquals(0, CharWidth.of(0x0301))
        assertEquals(0, CharWidth.of(0x200D))
        assertEquals(1, CharWidth.of('é'.code))
        assertEquals(1, CharWidth.of('─'.code))
    }
}

class EmulatorResizeTest {

    @Test
    fun aTallerScreenPullsRowsBackFromTheScrollback() {
        val t = Term(rows = 3)
        for (i in 1..5) t.feed("l$i\r\n")
        // screen: l4 l5 "" ; history l1..l3
        val cursorBefore = t.em.cursorY
        t.em.resize(20, 5)
        assertEquals(listOf("l2", "l3", "l4", "l5", ""), t.text)
        assertEquals(cursorBefore + 2, t.em.cursorY)
    }

    @Test
    fun aShorterScreenDropsEmptyRowsBelowTheCursorFirst() {
        val t = Term(rows = 5).feed("one\r\ntwo")
        t.em.resize(20, 3)
        assertEquals(listOf("one", "two", ""), t.text)
        assertEquals(0, t.em.historySize)
    }

    @Test
    fun aShorterScreenPushesTheTopRowsIntoTheScrollback() {
        val t = Term(rows = 4).feed("a\r\nb\r\nc\r\nd")
        t.em.resize(20, 2)
        assertEquals(listOf("c", "d"), t.text)
        assertEquals(2, t.em.historySize)
        assertEquals(1, t.em.cursorY)
    }

    @Test
    fun aNarrowerScreenCutsRowsAndAWiderOnePadsThem() {
        val t = Term(cols = 10).feed("0123456789")
        t.em.resize(4, 6)
        assertEquals("0123", t.row(0))
        t.em.resize(12, 6)
        assertEquals("0123", t.row(0))
        t.feed("${CSI}1;12Hz")
        assertEquals('z', t.row(0)[11])
    }

    @Test
    fun theCursorStaysInside() {
        val t = Term(cols = 20, rows = 6).feed("${CSI}6;20H")
        t.em.resize(5, 3)
        assertEquals(4, t.em.cursorX)
        assertEquals(2, t.em.cursorY)
    }

    @Test
    fun newTabStopsAppearOnAWiderScreen() {
        val t = Term(cols = 10)
        t.em.resize(30, 6)
        t.feed("\t\t\t")
        assertEquals(24, t.em.cursorX)
    }

    @Test
    fun theAlternateScreenResizesToo() {
        val t = Term(rows = 4).feed("${CSI}?1049hhi")
        t.em.resize(10, 8)
        assertEquals(8, t.text.size)
        assertEquals("hi", t.row(0))
        t.feed("${CSI}?1049l")
        assertEquals(8, t.text.size)
    }

    @Test
    fun resizingKeepsTheMarginsSane() {
        val t = Term(rows = 6).feed("${CSI}2;4r")
        t.em.resize(20, 10)
        t.feed("${CSI}10;1H\n")
        assertEquals(9, t.em.cursorY)
    }

    @Test
    fun resizingWhileTheAlternateScreenShowsKeepsTheMainRowsSafe() {
        val t = Term(rows = 4)
        for (i in 1..6) t.feed("m$i\r\n")
        t.feed("${CSI}?1049h")
        t.em.resize(20, 2)
        t.feed("${CSI}?1049l")
        assertEquals(2, t.text.size)
        assertTrue(t.em.cursorY in 0..1)
    }

    @Test
    fun theSizeIsKeptWithinLimits() {
        val t = Term()
        t.em.resize(0, 0)
        assertEquals(1, t.em.cols)
        assertEquals(1, t.em.rows)
        t.em.resize(5000, 5000)
        assertEquals(1000, t.em.cols)
        assertEquals(1000, t.em.rows)
    }

    @Test
    fun theScrollbackLimitCanChange() {
        val t = Term(rows = 2, scrollback = 100)
        for (i in 1..20) t.feed("l$i\r\n")
        t.em.scrollbackLimit = 5
        assertEquals(5, t.em.historySize)
        t.em.scrollbackLimit = 0
        assertEquals(0, t.em.historySize)
    }
}
