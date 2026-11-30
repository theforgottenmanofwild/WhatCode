package com.whatcode.editor.snippets

import com.whatcode.editor.snippets.HtmlAbbreviation.Syntax
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Many abbreviations in, the exact text out. A tab in the output is two spaces here. */
class EmmetTest {

    private fun out(abbr: String, syntax: Syntax = Syntax.HTML): String? =
        HtmlAbbreviation.expand(abbr, syntax)?.let { SnippetBody.parse(it, "", "  ").text }

    private fun wrapped(abbr: String, selected: String, syntax: Syntax = Syntax.HTML): String? =
        HtmlAbbreviation.wrap(abbr, selected, syntax)?.let { SnippetBody.parse(it, "", "  ").text }

    /** Where the cursor ends up: always the end of the text. */
    private fun cursorAtEnd(abbr: String, syntax: Syntax = Syntax.HTML): Boolean {
        val parsed = SnippetBody.parse(HtmlAbbreviation.expand(abbr, syntax)!!, "", "  ")
        return parsed.stops.isEmpty() && parsed.finalOffset == parsed.text.length
    }

    // ------------------------------------------------------------------ the operators

    @Test
    fun nestingMultiplyingAndNumbering() {
        assertEquals(
            "<ul>\n  <li><a href=\"\">Item 1</a></li>\n  <li><a href=\"\">Item 2</a></li>\n  <li><a href=\"\">Item 3</a></li>\n</ul>",
            out("ul>li*3>a{Item \$}"),
        )
    }

    @Test
    fun groupingWithSiblingsInsideAndAfter() {
        assertEquals(
            "<div>\n  <header>\n    <ul>\n      <li><a href=\"\"></a></li>\n      <li><a href=\"\"></a></li>\n    </ul>\n  </header>\n" +
                "  <footer>\n    <p></p>\n  </footer>\n</div>",
            out("div>(header>ul>li*2>a)+footer>p"),
        )
    }

    @Test
    fun aGroupRepeatsAndTakesTheNumberOfItsCopy() {
        assertEquals("<li><a href=\"\"></a></li>\n<li><a href=\"\"></a></li>", out("(li>a)*2"))
        assertEquals("<p>1</p>\n<hr>\n<p>2</p>\n<hr>", out("(p{\$}+hr)*2"))
    }

    @Test
    fun climbingOneAndSeveralLevels() {
        assertEquals("<div>\n  <p></p>\n  <ul>\n    <li></li>\n  </ul>\n</div>", out("div>p+ul>li"))
        assertEquals("<div>\n  <ul>\n    <li></li>\n  </ul>\n  <p></p>\n</div>", out("div>ul>li^p"))
        assertEquals("<div>\n  <ul>\n    <li></li>\n  </ul>\n</div>\n<p></p>", out("div>ul>li^^p"))
    }

    @Test
    fun numberingWidthDirectionAndStart() {
        assertEquals("<li class=\"n001\"></li>\n<li class=\"n002\"></li>", out("li.n\$\$\$*2"))
        assertEquals("<li>3</li>\n<li>2</li>\n<li>1</li>", out("li{\$@-}*3"))
        assertEquals("<li>3</li>\n<li>4</li>", out("li{\$@3}*2"))
        assertEquals("<li>5</li>\n<li>4</li>\n<li>3</li>", out("li{\$@-3}*3"))
        assertEquals("<h1></h1>\n<h2></h2>", out("h\$*2"))
    }

    @Test
    fun idsClassesAndAttributes() {
        assertEquals("<div id=\"a\" class=\"b c\"></div>", out("#a.b.c"))
        assertEquals("<a href=\"https://x.com\" target=\"_blank\">Go</a>", out("a[href=https://x.com target=_blank]{Go}"))
        assertEquals("<input type=\"checkbox\" checked=\"\">", out("input[type=checkbox checked]"))
        assertEquals("<div data-id=\"1\"></div>\n<div data-id=\"2\"></div>", out("div[data-id=\$]*2"))
        assertEquals("<p title=\"two words\"></p>", out("p[title=\"two words\"]"))
        assertEquals("<div id=\"x\" class=\"a b\"></div>", out("div[id=x class=\"a b\"]"))
    }

    @Test
    fun textAndTextWithNoTag() {
        assertEquals("<p>Hello</p>\n<p>World</p>", out("p{Hello}+p{World}"))
        assertEquals("just text", out("{just text}"))
        assertEquals("<p>a {b} c</p>", out("p{a {b} c}"))
        assertEquals("<p>cost \$5</p>", out("p{cost \$5}"))
    }

    @Test
    fun implicitTagNames() {
        assertEquals("<div class=\"wrap\">\n  <div class=\"item\"></div>\n  <div class=\"item\"></div>\n</div>", out(".wrap>.item*2"))
        assertEquals("<p><span class=\"b\"></span></p>", out("p>.b"))
        assertEquals("<ul>\n  <li class=\"x\"></li>\n</ul>", out("ul>.x"))
        assertEquals("<tr>\n  <td class=\"a\"></td>\n  <td class=\"b\"></td>\n</tr>", out("tr>.a+.b"))
    }

    @Test
    fun anItemInAListOrTableIsMadeByAPlus() {
        assertEquals("<ul>\n  <li></li>\n</ul>", out("ul+"))
        assertEquals("<table>\n  <tr>\n    <td></td>\n  </tr>\n</table>", out("table+"))
        assertEquals("<select name=\"\" id=\"\">\n  <option value=\"\"></option>\n</select>", out("select+"))
        assertNull(out("a+"))
    }

    // ------------------------------------------------------------------ names, short names and defaults

    @Test
    fun shortNamesAndTheirAttributes() {
        assertEquals("<blockquote></blockquote>", out("bq"))
        assertEquals("<a href=\"http://\"></a>", out("a:link"))
        assertEquals("<a href=\"mailto:\"></a>", out("a:mail"))
        assertEquals("<button type=\"submit\"></button>", out("btn:s"))
        assertEquals("<input type=\"checkbox\" name=\"\" id=\"\">", out("input:c"))
        assertEquals("<link rel=\"stylesheet\" href=\"style.css\">", out("link:css"))
        assertEquals("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">", out("meta:vp"))
        assertEquals("<form action=\"\" method=\"post\"></form>", out("form:post"))
    }

    @Test
    fun theBangAndTheDoctype() {
        assertEquals("<!DOCTYPE html>", out("!!!"))
        assertEquals(true, out("!")!!.startsWith("<!DOCTYPE html>\n<html lang=\"en\">"))
        assertEquals(out("!"), out("html:5"))
        assertNull(out("!", Syntax.JSX))
        assertNull(out("!", Syntax.XML))
    }

    // ------------------------------------------------------------------ lorem

    @Test
    fun loremWordsAndSentences() {
        assertEquals("<p>Lorem ipsum dolor sit amet.</p>", out("p>lorem5"))
        assertEquals("Lorem ipsum dolor.", out("lorem3"))
        assertEquals("Lorem ipsum dolor sit amet.", out("lipsum5"))
        assertEquals(30, out("lorem")!!.split(' ').size)
    }

    @Test
    fun eachCopyOfLoremHasOtherWords() {
        val two = out("p*2>lorem3")!!.lines()
        assertEquals("<p>Lorem ipsum dolor.</p>", two[0])
        assertNotEquals(two[0], two[1])
        assertEquals(true, two[1].startsWith("<p>") && two[1].endsWith(".</p>"))
        // No chance in it: the same abbreviation is the same text.
        assertEquals(out("p*3>lorem7"), out("p*3>lorem7"))
    }

    // ------------------------------------------------------------------ JSX, XML

    @Test
    fun jsxWritesClassNameHtmlForAndClosesEmptyTags() {
        assertEquals("<div className=\"box\"></div>", out(".box", Syntax.JSX))
        assertEquals("<label htmlFor=\"x\"></label>", out("label[for=x]", Syntax.JSX))
        assertEquals("<img src=\"\" alt=\"\" />", out("img", Syntax.JSX))
        assertEquals("<br />", out("br", Syntax.JSX))
        assertEquals("<input type=\"text\" />", out("input", Syntax.JSX))
        assertEquals("<Card />", out("Card/", Syntax.JSX))
    }

    @Test
    fun jsxTakesComponentsAndKeepsBraces() {
        assertEquals("<Button onClick={go}>Go</Button>", out("Button[onClick={go}]{Go}", Syntax.JSX))
        assertEquals("<List>\n  <Item className=\"a\"></Item>\n</List>", out("List>Item.a", Syntax.JSX))
        assertNull(out("hello", Syntax.JSX))
    }

    @Test
    fun htmlStaysWithClassAndOpenVoidTags() {
        assertEquals("<div class=\"box\"></div>", out(".box"))
        assertEquals("<br>", out("br"))
        assertNull(out("Card/"))
    }

    @Test
    fun xmlTakesEveryNameAndAddsNothing() {
        assertEquals("<item></item>", out("item", Syntax.XML))
        assertEquals("<a></a>", out("a", Syntax.XML))
        assertEquals("<br></br>", out("br", Syntax.XML))
        assertEquals("<item/>", out("item/", Syntax.XML))
        assertEquals("<root>\n  <item>\n    <name>1</name>\n  </item>\n  <item>\n    <name>2</name>\n  </item>\n</root>", out("root>item*2>name{\$}", Syntax.XML))
    }

    // ------------------------------------------------------------------ the cursor

    @Test
    fun theCursorAlwaysEndsAtTheEndOfTheText() {
        for (a in listOf("div", "a", "img", "ul>li*3", "input:c", "p>lorem5", "div#a.b[x=y]>p{t}", "ul+", "(li>a)*2")) {
            assertEquals(a, true, cursorAtEnd(a))
        }
        assertEquals(true, cursorAtEnd("Card/", Syntax.JSX))
        assertEquals(true, cursorAtEnd("item>name", Syntax.XML))
    }

    // ------------------------------------------------------------------ wrapping a selection

    @Test
    fun wrappingPutsTheTextInTheInnermostElement() {
        assertEquals("<div class=\"box\">hello</div>", wrapped("div.box", "hello"))
        assertEquals("<div>\n  <p>hi</p>\n</div>", wrapped("div>p", "hi"))
        assertEquals("<a href=\"http://x\"></a>", wrapped("a[href=\$#]", "http://x"))
    }

    @Test
    fun wrappingWithAStarGivesEachLineItsOwnCopy() {
        assertEquals("<ul>\n  <li>one</li>\n  <li>two</li>\n</ul>", wrapped("ul>li*", "one\ntwo"))
        assertEquals("<ul>\n  <li class=\"i1\">one</li>\n  <li class=\"i2\">two</li>\n</ul>", wrapped("ul>li.i\$*", "one\n\ntwo"))
        assertNull(wrapped("ul>li*", "   "))
    }

    // ------------------------------------------------------------------ things that are not abbreviations

    @Test
    fun notAbbreviations() {
        assertNull(out("div*0"))
        assertNull(out("div*101"))
        assertNull(out("(div"))
        assertNull(out("div)"))
        assertNull(out("div>>p"))
        assertNull(out("div[a=1"))
        assertNull(out("{unclosed"))
        assertNull(out("a".repeat(HtmlAbbreviation.MAX_LENGTH + 1)))
        assertNull(out("div*100>p*100"))
    }

    // ------------------------------------------------------------------ the cursor, when it goes to the empty places

    /** The text with each tab stop marked, as `|1|`, and `|0|` for where the cursor ends up after the last one. */
    private fun marked(abbr: String, syntax: Syntax = Syntax.HTML): String? {
        val body = HtmlAbbreviation.expand(abbr, syntax, tabStops = true) ?: return null
        val p = SnippetBody.parse(body, "", "  ")
        val marks = ArrayList<Pair<Int, String>>()
        for (st in p.stops) marks.add(st.start to "|${st.index}|")
        marks.add(p.finalOffset to "|0|")
        val sb = StringBuilder(p.text)
        for ((at, mark) in marks.sortedByDescending { it.first }) sb.insert(at, mark)
        return sb.toString()
    }

    @Test
    fun anEmptyAttributeAndAnEmptyElementAreTabStopsInTheOrderWritten() {
        assertEquals("<a href=\"|1|\">|2|</a>|0|", marked("a"))
        assertEquals("<div>|1|</div>|0|", marked("div"))
        assertEquals("<ul>\n  <li>|1|</li>\n  <li>|2|</li>\n</ul>|0|", marked("ul>li*2"))
    }

    @Test
    fun aWrittenValueOrTextIsNotATabStop() {
        assertEquals("<div>hi</div>|0|", marked("div{hi}"))
        assertEquals("<a href=\"x\">|1|</a>|0|", marked("a[href=x]"))
    }

    @Test
    fun tabStopsWorkInJsxAndXmlToo() {
        assertEquals("<img src=\"|1|\" alt=\"|2|\" />|0|", marked("img", Syntax.JSX))
        assertEquals("<item>|1|</item>|0|", marked("item", Syntax.XML))
    }

    @Test
    fun theDefaultStillPutsTheCursorAtTheEnd() {
        assertEquals(HtmlAbbreviation.expand("a>b", Syntax.XML), HtmlAbbreviation.expand("a>b", Syntax.XML, tabStops = false))
        assertEquals(true, cursorAtEnd("ul>li*3"))
    }

    @Test
    fun theChoiceIsReadFromItsKey() {
        assertEquals(AbbreviationCursor.END, AbbreviationCursor.fromKey(null))
        assertEquals(AbbreviationCursor.END, AbbreviationCursor.fromKey("other"))
        assertEquals(AbbreviationCursor.STOPS, AbbreviationCursor.fromKey("stops"))
    }
}
