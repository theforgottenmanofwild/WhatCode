package com.whatcode.editor.snippets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The CSS abbreviations with a keyword (`pos:a`) or written in part (`pad`): many in, the exact text out. */
class EmmetCssTest {

    private fun css(abbr: String) = CssAbbreviation.expand(abbr)?.let { SnippetBody.parse(it).text }

    @Test
    fun aKeywordByItsFirstLetters() {
        assertEquals("position: absolute;", css("pos:a"))
        assertEquals("position: relative;", css("pos:r"))
        assertEquals("position: fixed;", css("pos:f"))
        assertEquals("position: static;", css("pos:s"))
        assertEquals("overflow: hidden;", css("ov:h"))
        assertEquals("overflow: auto;", css("ov:a"))
        assertEquals("display: flex;", css("d:f"))
        assertEquals("display: none;", css("d:n"))
        assertEquals("display: inline;", css("d:i"))
        assertEquals("display: grid;", css("d:g"))
        assertEquals("text-align: center;", css("ta:c"))
        assertEquals("font-weight: bold;", css("fw:b"))
        assertEquals("cursor: pointer;", css("cur:p"))
        assertEquals("box-sizing: border-box;", css("bxz:b"))
    }

    @Test
    fun aKeywordByTheInitialsOfItsWords() {
        assertEquals("justify-content: space-between;", css("jc:sb"))
        assertEquals("justify-content: space-around;", css("jc:sa"))
        assertEquals("align-items: flex-end;", css("ai:fe"))
        assertEquals("align-items: flex-start;", css("ai:fs"))
        assertEquals("display: inline-block;", css("d:ib"))
        assertEquals("flex-direction: column;", css("fd:c"))
        assertEquals("flex-direction: row-reverse;", css("fd:rr"))
    }

    @Test
    fun auto_and_theOtherWordsEveryPropertyTakes() {
        assertEquals("margin: auto;", css("m:a"))
        assertEquals("width: auto;", css("w:a"))
        assertEquals("margin: inherit;", css("m:inh"))
    }

    @Test
    fun aPropertyWrittenInPart() {
        assertEquals("padding: ;", css("pad"))
        assertEquals("width: ;", css("wid"))
        assertEquals("margin: ;", css("mar"))
        assertEquals("color: ;", css("color"))
        assertEquals("font: ;", css("fon"))
        assertEquals("background: ;", css("back"))
        assertEquals("padding: auto;", css("pad:a"))
    }

    @Test
    fun aPartOfAPropertyLeavesOneTabStop() {
        assertEquals(1, SnippetBody.parse(CssAbbreviation.expand("pad")!!).stops.size)
        assertEquals(0, SnippetBody.parse(CssAbbreviation.expand("pos:a")!!).stops.size)
    }

    @Test
    fun theShortNamesAddedForTheFuzzyForms() {
        assertEquals("visibility: hidden;", css("v:h"))
        assertEquals("float: left;", css("fl:l"))
        assertEquals("white-space: nowrap;", css("whs:n"))
        assertEquals("object-fit: cover;", css("of:c"))
        assertEquals("background-size: cover;", css("bgsz:c"))
        assertEquals("pointer-events: none;", css("pe:n"))
    }

    @Test
    fun wordsAndSelectorsAreLeftAlone() {
        for (w in listOf("main", "div", "header", "span", "mx", "pos:x", "pos:", ":a", "zz:a", "Pos:a", "m:zzz", "p:hover", "a:hover")) {
            assertNull(w, css(w))
        }
    }

    @Test
    fun theOlderFormsStillWork() {
        assertEquals("margin: 10px;", css("m10"))
        assertEquals("display: flex;", css("df"))
        assertEquals("color: #ffffff;", css("c#f"))
        assertEquals("font-size: 14px;", css("fz14"))
        assertEquals("background-color: ;", css("bgc"))
    }
}
