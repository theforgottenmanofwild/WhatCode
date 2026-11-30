package com.whatcode.editor.snippets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AbbreviationsTest {

    /** What [abbr] turns into, as the text put in (tab stops filled with their text). */
    private fun html(abbr: String): String? = HtmlAbbreviation.expand(abbr)?.let { SnippetBody.parse(it, "", "  ").text }

    /** The cursor always ends at the end of the text: there are no tab stops in an expanded tag. */
    private fun stops(abbr: String): Int = SnippetBody.parse(HtmlAbbreviation.expand(abbr)!!).stops.size

    @Test
    fun aTagWithIdAndClasses() {
        assertEquals("<div id=\"main\" class=\"a b\"></div>", html("div#main.a.b"))
        assertEquals(0, stops("div#main.a.b"))
    }

    @Test
    fun noTagNameIsADivOrWhatSuitsTheParent() {
        assertEquals("<div class=\"box\"></div>", html(".box"))
        assertEquals("<ul>\n  <li class=\"x\"></li>\n</ul>", html("ul>.x"))
        assertEquals("<table>\n  <tr class=\"r\">\n    <td class=\"c\"></td>\n  </tr>\n</table>", html("table>.r>.c"))
    }

    @Test
    fun childrenSiblingsAndClimbing() {
        assertEquals("<nav><a href=\"\"></a></nav>\n<main></main>", html("nav>a^main"))
        assertEquals("<h1></h1>\n<p></p>", html("h1+p"))
        assertEquals("<div>\n  <p><span></span></p>\n</div>\n<footer></footer>", html("div>p>span^^footer"))
    }

    @Test
    fun climbingPastTheTopGoesOnAtTheTop() {
        assertEquals("<div>\n  <p></p>\n</div>\n<span></span>", html("div>p^^^span"))
    }

    @Test
    fun repeatingNumbersTheCopies() {
        assertEquals(
            "<ul>\n  <li class=\"item1\"></li>\n  <li class=\"item2\"></li>\n  <li class=\"item3\"></li>\n</ul>",
            html("ul>li.item$*3"),
        )
        assertEquals(0, stops("ul>li.item$*3"))
        assertEquals("<p>01</p>\n<p>02</p>", html("p{$$}*2"))
    }

    @Test
    fun aChildTakesTheNumberOfItsRepeatedParent() {
        assertEquals("<li><a href=\"#1\">1</a></li>\n<li><a href=\"#2\">2</a></li>", html("li*2>a[href=#$]{$}"))
    }

    @Test
    fun groupsRepeat() {
        assertEquals("<dt></dt>\n<dd></dd>\n<dt></dt>\n<dd></dd>", html("(dt+dd)*2"))
        assertEquals("<dl>\n  <dt></dt>\n  <dd></dd>\n</dl>", html("dl>(dt+dd)"))
    }

    @Test
    fun attributesAndText() {
        assertEquals("<input type=\"email\" required=\"\">", html("input[type=email required]"))
        assertEquals("<a href=\"x y\">Go</a>", html("a[href=\"x y\"]{Go}"))
        assertEquals("<p>Hello, world</p>", html("p{Hello, world}"))
    }

    @Test
    fun voidTagsAndDefaults() {
        assertEquals("<img src=\"\" alt=\"\">", html("img"))
        assertEquals(0, stops("img"))
        assertEquals("<br>", html("br"))
        assertEquals("<input type=\"text\">", html("input"))
        assertEquals("<link rel=\"stylesheet\" href=\"\">", html("link"))
    }

    @Test
    fun textKeepsItsDollarsAndBraces() {
        assertEquals("<p>a \\ b</p>", html("p{a \\ b}"))
        assertEquals("<code>x$</code>", html("code{x$}"))
    }

    @Test
    fun customTagsWithAHyphen() {
        assertEquals("<my-card></my-card>", html("my-card"))
    }

    @Test
    fun aWordThatIsNoTagIsLeftAlone() {
        assertNull(html("hello"))
        assertNull(html("file.txt"))
        assertNull(html("e.g."))
        assertNull(html("div>"))
        assertNull(html("p{unclosed"))
        assertNull(html("li*0"))
        assertNull(html("li*1000"))
        assertNull(html("a]"))
        assertNull(html(""))
    }

    @Test
    fun tooManyElementsAreRefused() {
        assertNull(html("div*100>p*100"))
    }

    @Test
    fun theBangIsAPage() {
        val page = html("!")!!
        assertEquals(true, page.startsWith("<!DOCTYPE html>"))
        assertEquals(true, page.contains("<title>Document</title>"))
    }

    // ------------------------------------------------------------------ CSS

    private fun css(abbr: String) = CssAbbreviation.expand(abbr)?.let { SnippetBody.parse(it).text }

    @Test
    fun cssNumbersGetPixelsOrTheirUnit() {
        assertEquals("margin: 10px;", css("m10"))
        assertEquals("padding: 10px 20px;", css("p10-20"))
        assertEquals("width: 50%;", css("w50p"))
        assertEquals("font-size: 1.5rem;", css("fz1.5r"))
        assertEquals("margin: -10px auto;", css("m-10-auto"))
        assertEquals("margin: 0;", css("m0"))
        assertEquals("height: 100vh;", css("h100v"))
    }

    @Test
    fun plainNumbersHaveNoUnit() {
        assertEquals("font-weight: 700;", css("fw700"))
        assertEquals("line-height: 1.4;", css("lh1.4"))
        assertEquals("z-index: 10;", css("zi10"))
    }

    @Test
    fun colours() {
        assertEquals("color: #ffffff;", css("c#f"))
        assertEquals("background-color: #e0e0e0;", css("bgc#e0"))
        assertEquals("color: #abc;", css("c#abc"))
        assertNull(css("c#abcd"))
        assertNull(css("c#xyz"))
    }

    @Test
    fun keywordsAndBareProperties() {
        assertEquals("display: flex;", css("df"))
        assertEquals("justify-content: space-between;", css("jcsb"))
        assertEquals("background-color: ;", css("bgc"))
        assertEquals(1, SnippetBody.parse(CssAbbreviation.expand("bgc")!!).stops.size)
        assertNull(css("m"))
    }

    @Test
    fun cssWordsThatAreNotAbbreviations() {
        assertNull(css("mx"))
        assertNull(css("m10-"))
        assertNull(css("m1.2.3"))
        assertNull(css("zz10"))
    }

    // ------------------------------------------------------------------ finding them before the cursor

    private fun hit(t: String, lang: String) = Abbreviations.trigger(t, t.length, t.length, lang)

    @Test
    fun anHtmlAbbreviationIsFoundAfterTheIndentAndAfterATag() {
        assertEquals(2, hit("  ul>li", "HTML")!!.start)
        assertEquals(3, hit("<p>ul>li", "HTML")!!.start)
        assertEquals(15, hit("<div class=\"a\">ul", "HTML")!!.start)
        assertEquals(0, hit("p{Hello world}", "HTML")!!.start)
    }

    @Test
    fun htmlInsideATagOrPlainWordsIsNot() {
        assertNull(hit("<a href=\"x\" div", "HTML"))
        assertNull(hit("Hello world", "HTML"))
        assertNull(hit("<li>item", "HTML"))
        assertNull(hit("ul>li", "Markdown"))
    }

    @Test
    fun theAbbreviationMustEndAtTheCursor() {
        assertNull(Abbreviations.trigger("ul>lix", 5, 5, "HTML"))
        assertNull(Abbreviations.trigger("ul>li", 2, 5, "HTML"))
    }

    @Test
    fun cssIsOnlyExpandedWhereADeclarationStarts() {
        assertEquals(6, hit("a {\n  m10", "CSS")!!.start)
        assertEquals(16, hit("a { color: red; m10", "SCSS")!!.start)
        assertNull(hit("m10", "CSS"))
        assertNull(hit("a { color: m10", "CSS"))
        assertNull(hit("a {} df", "CSS"))
        assertEquals(4, hit("a { df", "Less")!!.start)
    }

    // ------------------------------------------------------------------ XML, SVG and JSX files

    private fun jsx(t: String, lang: String = "JavaScript") = Abbreviations.trigger(t, t.length, t.length, lang, true)

    @Test
    fun xmlAndSvgTakeAnyName() {
        assertEquals(9, hit("<root>\n  item>name", "XML")!!.start)
        assertEquals("<item>\n\t<name></name>\n</item>", hit("<root>\n  item>name", "XML")!!.body)
        assertEquals(2, hit("  g>path", "SVG")!!.start)
        assertNull(hit("<root>\n  ", "XML"))
    }

    @Test
    fun jsxExpandsWhereMarkupCanStart() {
        assertEquals(7, jsx("return ul>li")!!.start)
        assertEquals(10, jsx("const x = ul>li")!!.start)
        assertEquals(2, jsx("  .box", "TypeScript")!!.start)
        assertEquals("<div className=\"box\"></div>", jsx("return .box")!!.body)
        assertEquals("<Card />", jsx("  Card/")!!.body)
        assertEquals(8, jsx("cond && p")!!.start)
    }

    @Test
    fun jsxLeavesCodeAlone() {
        assertNull(jsx("for (let i = 0; i"))
        assertNull(jsx("if (ok) div"))
        assertNull(Abbreviations.trigger("  div", 5, 5, "JavaScript", false))
        assertNull(jsx("  div", "Python"))
    }

    @Test
    fun onlyJsxAndTsxFilesAreJsxFiles() {
        assertEquals(true, Abbreviations.isJsxFile("App.jsx"))
        assertEquals(true, Abbreviations.isJsxFile("Main.TSX"))
        assertEquals(false, Abbreviations.isJsxFile("app.js"))
        assertEquals(false, Abbreviations.isJsxFile("types.ts"))
    }

    @Test
    fun cssFindsTheColonOfNameAndKeyword() {
        assertEquals(6, hit("a {\n  pos:a", "CSS")!!.start)
        assertEquals("position: absolute;", hit("a {\n  pos:a", "CSS")!!.body)
        val t = "a {\n  &:hover {\n    d:f"
        assertEquals(t.indexOf("d:f"), hit(t, "SCSS")!!.start)
        assertNull(hit("a {\n  color:red", "CSS"))
        assertNull(hit("a {\n  &:hover", "SCSS"))
    }

    // ------------------------------------------------------------------ the hint above the cursor

    private fun preview(t: String, lang: String, jsx: Boolean = false) = Abbreviations.preview(t, t.length, t.length, lang, jsx)

    @Test
    fun theHintShowsWhatTabWouldPutIn() {
        assertEquals("<ul>\n  <li></li>\n  <li></li>\n</ul>", preview("  ul>li*2", "HTML"))
        assertEquals("<p>x</p>", preview("<div>p{x}", "HTML"))
        assertEquals("display: flex;", preview("a {\n  df", "CSS"))
        assertEquals("position: absolute;", preview("a {\n  pos:a", "SCSS"))
        assertEquals("<div className=\"box\"></div>", preview("return .box", "JavaScript", true))
        assertEquals("<item></item>", preview("item", "XML"))
    }

    @Test
    fun noHintForAWordOfASentenceOrOutsideItsFiles() {
        assertNull(preview("Fill in the form", "HTML"))
        assertNull(preview("see the link", "XML"))
        assertNull(preview("hello", "HTML"))
        assertNull(preview("ul>li", "Markdown"))
        assertNull(preview("  div", "JavaScript", false))
        assertNull(Abbreviations.preview("ul>li", 0, 5, "HTML"))
    }

    @Test
    fun aLongHintIsCut() {
        val tall = preview("ul>li*10", "HTML")!!.lines()
        assertEquals(Abbreviations.PREVIEW_LINES + 1, tall.size)
        assertEquals("\u2026", tall.last())
        val wide = preview("p{" + "x".repeat(100) + "}", "HTML")!!
        assertEquals(Abbreviations.PREVIEW_WIDTH, wide.length)
        assertEquals(true, wide.endsWith("\u2026"))
    }

    @Test
    fun theCursorChoiceReachesMarkupButNotCss() {
        val html = Abbreviations.trigger("a", 1, 1, "HTML", false, AbbreviationCursor.STOPS)!!
        assertEquals("<a href=\"\${1}\">\${2}</a>", html.body)
        assertEquals("<a href=\"\"></a>", Abbreviations.trigger("a", 1, 1, "HTML")!!.body)
        val css = "a {\n  bgc"
        assertEquals(
            Abbreviations.trigger(css, css.length, css.length, "CSS")!!.body,
            Abbreviations.trigger(css, css.length, css.length, "CSS", false, AbbreviationCursor.STOPS)!!.body,
        )
    }
}
