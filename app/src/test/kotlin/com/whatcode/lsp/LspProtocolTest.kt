package com.whatcode.lsp

import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LspProtocolTest {

    private fun json(s: String) = Json.parse(s)

    @Test
    fun aMessageIsFramedWithItsLengthInBytes() {
        val body = """{"x":"é"}"""
        val framed = String(Lsp.frame(body), Charsets.UTF_8)
        assertEquals("Content-Length: ${body.toByteArray().size}\r\n\r\n$body", framed)
        assertEquals(body, Lsp.readFrame(ByteArrayInputStream(Lsp.frame(body))))
    }

    @Test
    fun severalMessagesAreReadOneByOneAndTheEndIsNull() {
        val s = ByteArrayInputStream(Lsp.frame("{}") + Lsp.frame("[1]"))
        assertEquals("{}", Lsp.readFrame(s))
        assertEquals("[1]", Lsp.readFrame(s))
        assertNull(Lsp.readFrame(s))
    }

    @Test
    fun otherHeadersAndAnyCaseAreAccepted() {
        val raw = "content-length: 2\r\nContent-Type: application/vscode-jsonrpc; charset=utf-8\r\n\r\n{}"
        assertEquals("{}", Lsp.readFrame(ByteArrayInputStream(raw.toByteArray())))
    }

    @Test
    fun brokenFramesAreErrorsNotHangs() {
        for (raw in listOf("Content-Length: 10\r\n\r\n{}", "Content-Length: 5", "Foo: 1\r\n\r\n", "Content-Length: 99999999999\r\n\r\n")) {
            try {
                Lsp.readFrame(ByteArrayInputStream(raw.toByteArray()))
                fail("accepted: $raw")
            } catch (_: EOFException) {
            } catch (_: IOException) {
            }
        }
    }

    @Test
    fun positionsCountLinesAndUtf16Characters() {
        val t = "ab\ncd😀e\n\nlast"
        assertEquals(0 to 0, Lsp.position(t, 0))
        assertEquals(0 to 2, Lsp.position(t, 2))
        assertEquals(1 to 0, Lsp.position(t, 3))
        assertEquals(1 to 5, Lsp.position(t, 8)) // the emoji is two units
        assertEquals(3 to 4, Lsp.position(t, t.length))
        assertEquals(3, Lsp.offset(t, 1, 0) - 0)
        assertEquals(8, Lsp.offset(t, 1, 5))
        for (i in 0..t.length) {
            val (l, c) = Lsp.position(t, i)
            assertEquals(i, Lsp.offset(t, l, c))
        }
    }

    @Test
    fun offsetsAreClampedToTheirLineAndToTheText() {
        val t = "ab\ncd"
        assertEquals(2, Lsp.offset(t, 0, 99))
        assertEquals(t.length, Lsp.offset(t, 9, 0))
        assertEquals(3, Lsp.offset(t, 1, -4))
    }

    @Test
    fun windowsAndOldMacLineEndingsCountAsOneBreak() {
        val t = "a\r\nb\rc"
        assertEquals(1 to 0, Lsp.position(t, 3))
        assertEquals(2 to 0, Lsp.position(t, 5))
        assertEquals(3, Lsp.offset(t, 1, 0))
        assertEquals(5, Lsp.offset(t, 2, 0))
        assertEquals(1, Lsp.offset(t, 0, 5))
    }

    @Test
    fun diagnosticsAreRead() {
        val (uri, list) = Lsp.diagnostics(
            json("""{"uri":"file:///a.kt","diagnostics":[{"range":{"start":{"line":1,"character":2},"end":{"line":1,"character":5}},"severity":2,"message":"careful","source":"kt"},{"range":{"start":{"line":0,"character":0},"end":{"line":0,"character":1}},"message":"no severity"},{"message":"no range"}]}"""),
        )!!
        assertEquals("file:///a.kt", uri)
        assertEquals(2, list.size)
        assertEquals(Diagnostic.WARNING, list[0].severity)
        assertEquals(listOf(1, 2, 1, 5), listOf(list[0].startLine, list[0].startChar, list[0].endLine, list[0].endChar))
        assertEquals("kt", list[0].source)
        assertEquals(Diagnostic.ERROR, list[1].severity)
        assertNull(Lsp.diagnostics(json("""{"diagnostics":[]}""")))
        assertNull(Lsp.diagnostics(null))
    }

    @Test
    fun completionsComeFromAListOrFromItemsAndKeepTheTextToInsert() {
        val items = """[{"label":"alpha"},{"label":"push(…)","insertText":"push(${'$'}{1:value})${'$'}0","insertTextFormat":2},{"label":"edit","textEdit":{"range":{"start":{"line":0,"character":0},"end":{"line":0,"character":1}},"newText":"edited"},"detail":"fn"},{"nolabel":1}]"""
        for (shape in listOf(items, """{"isIncomplete":false,"items":$items}""")) {
            val c = Lsp.completions(json(shape))
            assertEquals(listOf("alpha", "push(value)", "edited"), c.map { it.insert })
            assertEquals(listOf("alpha", "push(…)", "edit"), c.map { it.label })
            assertEquals("fn", c[2].detail)
        }
        assertTrue(Lsp.completions(null).isEmpty())
    }

    @Test
    fun snippetsBecomePlainText() {
        assertEquals("for (item in items) {\n    \n}", Lsp.plainSnippet("for (\${1:item} in \${2:items}) {\n    \$0\n}"))
        assertEquals("a", Lsp.plainSnippet("\${1|a,b,c|}"))
        assertEquals("price \$5", Lsp.plainSnippet("price \\\$5"))
        assertEquals("f(x)", Lsp.plainSnippet("f(\${1:\${2:x}})"))
        assertEquals("", Lsp.plainSnippet("\${open"))
    }

    @Test
    fun hoverIsReadInEveryShape() {
        assertEquals("plain", Lsp.hover(json("""{"contents":"plain"}""")))
        assertEquals("int x", Lsp.hover(json("""{"contents":{"language":"c","value":"int x"}}""")))
        assertEquals("**b**", Lsp.hover(json("""{"contents":{"kind":"markdown","value":"**b**"}}""")))
        assertEquals("fn f()\n\nDoes f.", Lsp.hover(json("""{"contents":[{"language":"rust","value":"fn f()"},"Does f."]}""")))
        assertEquals("code", Lsp.hover(json("""{"contents":{"kind":"markdown","value":"```kotlin\ncode\n```"}}""")))
        assertNull(Lsp.hover(json("""{"contents":""}""")))
        assertNull(Lsp.hover(null))
    }

    @Test
    fun definitionsAreReadAsOnePlaceAListOrLinks() {
        val one = Lsp.locations(json("""{"uri":"file:///a","range":{"start":{"line":3,"character":4},"end":{"line":3,"character":6}}}"""))
        assertEquals(listOf("file:///a", "3", "4"), listOf(one[0].uri, one[0].line.toString(), one[0].character.toString()))
        val links = Lsp.locations(json("""[{"targetUri":"file:///b","targetRange":{"start":{"line":0,"character":0},"end":{"line":9,"character":0}},"targetSelectionRange":{"start":{"line":1,"character":7},"end":{"line":1,"character":9}}}]"""))
        assertEquals(1, links[0].line)
        assertEquals(7, links[0].character)
        assertTrue(Lsp.locations(null).isEmpty())
    }

    @Test
    fun editsAreAppliedAgainstTheTextAsItWas() {
        val text = "one two\nthree"
        val edits = listOf(
            RangeEdit(1, 0, 1, 5, "3"),
            RangeEdit(0, 0, 0, 3, "1"),
            RangeEdit(0, 7, 0, 7, "!"),
        )
        assertEquals("1 two!\n3", Lsp.applyEdits(text, edits))
        assertEquals(text, Lsp.applyEdits(text, emptyList()))
    }

    @Test
    fun overlappingEditsDoNotCorruptTheText() {
        val out = Lsp.applyEdits("abcdef", listOf(RangeEdit(0, 1, 0, 4, "X"), RangeEdit(0, 2, 0, 3, "Y")))
        assertEquals("aXef", out)
    }

    @Test
    fun renameReadsBothFormsOfWorkspaceEdit() {
        val e = """{"range":{"start":{"line":0,"character":0},"end":{"line":0,"character":1}},"newText":"n"}"""
        val a = Lsp.workspaceEdit(json("""{"changes":{"file:///a":[$e,$e]}}"""))
        assertEquals(2, a["file:///a"]!!.size)
        val b = Lsp.workspaceEdit(json("""{"documentChanges":[{"textDocument":{"uri":"file:///b","version":1},"edits":[$e]},{"kind":"rename"}]}"""))
        assertEquals(listOf("file:///b"), b.keys.toList())
        assertTrue(Lsp.workspaceEdit(null).isEmpty())
    }

    @Test
    fun projectSymbolsAreReadFromBothFormsOfTheAnswer() {
        val info = """{"name":"Foo","kind":5,"containerName":"ns","location":{"uri":"file:///a","range":{"start":{"line":2,"character":6},"end":{"line":2,"character":9}}}}"""
        val late = """{"name":"Bar","kind":12,"location":{"uri":"file:///b"},"tags":[1]}"""
        val out = Lsp.workspaceSymbols(json("[$info,$late]"))
        assertEquals(listOf("Foo", "Bar"), out.map { it.name })
        assertEquals(listOf(2, -1), out.map { it.line })
        assertEquals(listOf("ns", null), out.map { it.container })
        assertEquals(listOf(false, true), out.map { it.deprecated })
        assertTrue(Lsp.workspaceSymbols(null).isEmpty())
    }
}
