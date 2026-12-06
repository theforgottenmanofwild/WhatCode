package com.whatcode.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTest {

    private fun styled(doc: Markdown.Doc, kind: Markdown.Kind) =
        doc.spans.filter { it.kind == kind }.map { doc.text.substring(it.start, it.end) }

    @Test
    fun aCodeBlockKeepsItsLinesAndLosesItsFences() {
        val doc = Markdown.parse("```kotlin\nfun f(x: Int): Int\n```\n\nAdds one.")
        assertEquals("fun f(x: Int): Int\n\nAdds one.", doc.text)
        assertEquals(listOf("fun f(x: Int): Int"), styled(doc, Markdown.Kind.BLOCK))
    }

    @Test
    fun anUnclosedCodeBlockEndsWithTheText() {
        val doc = Markdown.parse("```\na\nb")
        assertEquals("a\nb", doc.text)
        assertEquals(listOf("a\nb"), styled(doc, Markdown.Kind.BLOCK))
    }

    @Test
    fun inlineStylesAreTakenOutOfTheText() {
        val doc = Markdown.parse("Use `name` for **this** and *that*.")
        assertEquals("Use name for this and that.", doc.text)
        assertEquals(listOf("name"), styled(doc, Markdown.Kind.CODE))
        assertEquals(listOf("this"), styled(doc, Markdown.Kind.BOLD))
        assertEquals(listOf("that"), styled(doc, Markdown.Kind.ITALIC))
    }

    @Test
    fun aWordWithUnderscoresIsNotMadeItalic() {
        val doc = Markdown.parse("call my_long_name now")
        assertEquals("call my_long_name now", doc.text)
        assertTrue(doc.spans.isEmpty())
    }

    @Test
    fun aLinkKeepsItsWordsAndItsAddress() {
        val doc = Markdown.parse("See [the guide](https://example.com/a) first")
        assertEquals("See the guide first", doc.text)
        val link = doc.spans.single()
        assertEquals(Markdown.Kind.LINK, link.kind)
        assertEquals("https://example.com/a", link.arg)
        assertEquals("the guide", doc.text.substring(link.start, link.end))
    }

    @Test
    fun headingsBulletsAndQuotesAreMarked() {
        val doc = Markdown.parse("# Title\n- one\n- two\n> note")
        assertEquals("Title\n\u2022 one\n\u2022 two\nnote", doc.text)
        assertEquals(listOf("Title"), styled(doc, Markdown.Kind.HEADING))
        assertEquals(listOf("note"), styled(doc, Markdown.Kind.QUOTE))
    }

    @Test
    fun htmlAndEntitiesAreCleanedUp() {
        assertEquals("a\nb <c> & d", Markdown.parse("a<br>b &lt;c&gt; &amp; <span>d</span>").text)
    }

    @Test
    fun anEscapedMarkIsKeptAsItIs() {
        assertEquals("2 * 3 * 4", Markdown.parse("2 \\* 3 \\* 4").text)
    }

    @Test
    fun emptyInputGivesAnEmptyDocument() {
        assertTrue(Markdown.parse("  \n\n ").isEmpty)
    }

    @Test
    fun blankLinesAreNotStacked() {
        assertEquals("a\n\nb", Markdown.parse("a\n\n\n\n\nb").text)
    }
}
