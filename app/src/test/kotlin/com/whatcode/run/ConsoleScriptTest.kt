package com.whatcode.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsoleScriptTest {

    // ------------------------------------------------------------------ let and const stay defined on the next line

    @Test
    fun topLevelLetAndConstBecomeVar() {
        assertEquals("var a = 1", ConsoleScript.prepare("let a = 1"))
        assertEquals("var b = 2; var c = 3", ConsoleScript.prepare("const b = 2; let c = 3"))
        assertEquals("var a = 1\nvar b = a", ConsoleScript.prepare("let a = 1\nconst b = a"))
        assertEquals("var {a, b} = o", ConsoleScript.prepare("const {a, b} = o"))
        assertEquals("var [x, y] = z", ConsoleScript.prepare("let [x, y] = z"))
        assertEquals("  var a = 1", ConsoleScript.prepare("  let a = 1"))
    }

    @Test
    fun otherLetAndConstAreLeftAlone() {
        for (code in listOf(
            "for (let i = 0; i < 3; i++) {}",
            "{ let x = 1 }",
            "if (a) { const b = 2 }",
            "function f() { let a = 1 }",
            "\"let a = 1\"",
            "'a; let b = 2'",
            "`let a = 1`",
            "// let a = 1",
            "/* let a = 1 */ x",
            "x = 'a'; y = 'let b'",
            "let = 1",
            "letter = 1",
            "constant = 2",
            "a.let b",
        )) {
            assertEquals(code, code, ConsoleScript.prepare(code))
        }
    }

    @Test
    fun aDeclarationAfterAnotherStatementIsStillChanged() {
        assertEquals("x = 1; var y = 2", ConsoleScript.prepare("x = 1; let y = 2"))
        assertEquals("f(1)\nvar y = 2", ConsoleScript.prepare("f(1)\nlet y = 2"))
        assertEquals("// note\nvar y = 2", ConsoleScript.prepare("// note\nlet y = 2"))
        assertEquals("var s = 'a; let b'; var t = 1", ConsoleScript.prepare("let s = 'a; let b'; let t = 1"))
    }

    // ------------------------------------------------------------------ declarations of named functions

    @Test
    fun aNamedFunctionDeclarationRunsAsStatements() {
        assertTrue(ConsoleScript.isDeclaration("function f() {}"))
        assertTrue(ConsoleScript.isDeclaration("  async function g() {}"))
        assertTrue(ConsoleScript.isDeclaration("function* h() {}"))
        assertTrue(ConsoleScript.isDeclaration("function \$x(a) { return a }"))
        assertFalse(ConsoleScript.isDeclaration("(function () {})"))
        assertFalse(ConsoleScript.isDeclaration("function () {}"))
        assertFalse(ConsoleScript.isDeclaration("f()"))
        assertFalse(ConsoleScript.isDeclaration("x = function f() {}"))
    }

    // ------------------------------------------------------------------ the script sent to the page

    @Test
    fun theStartScriptCarriesTheLineAsAStringLiteral() {
        val s = ConsoleScript.start(7, "let a = \"x\"\nb")
        assertTrue(s.endsWith(";window.__wc.run(7,\"var a = \\\"x\\\"\\nb\",false);"))
        assertTrue(s.contains("__wc"))
        assertTrue(ConsoleScript.start(8, "function f() {}").endsWith(",true);"))
        // A page that ends a string on U+2028 in an older engine cannot break the line.
        assertEquals("\"a\\u2028b\"", ConsoleScript.literal("a\u2028b"))
    }

    @Test
    fun theScriptNeedsNoDollarSign() {
        // It is a Kotlin string; a dollar sign in it would be taken for a template.
        val s = ConsoleScript.start(1, "1")
        assertFalse(s.substringBefore(";window.__wc.run").contains('$'))
    }

    @Test
    fun pollAndDropAskTheSamePage() {
        assertEquals("(window.__wc?window.__wc.poll(3):null)", ConsoleScript.poll(3))
        assertEquals("(window.__wc?window.__wc.drop(3):null)", ConsoleScript.drop(3))
    }

    // ------------------------------------------------------------------ what comes back

    @Test
    fun noAnswerYetIsPendingAndAMissingPageIsGone() {
        assertTrue(ConsoleScript.decode("\"\"") is ConsoleScript.Step.Pending)
        assertTrue(ConsoleScript.decode(null) is ConsoleScript.Step.Gone)
        assertTrue(ConsoleScript.decode("null") is ConsoleScript.Step.Gone)
    }

    @Test
    fun anAnswerIsReadFromItsQuotedJson() {
        val raw = "\"{\\\"ok\\\":true,\\\"v\\\":{\\\"t\\\":\\\"number\\\",\\\"v\\\":\\\"2\\\"}}\""
        val step = ConsoleScript.decode(raw) as ConsoleScript.Step.Done
        assertTrue(step.outcome.ok)
        assertEquals("\u2190 2", ConsoleTree(step.outcome).text())
    }

    @Test
    fun anAnswerThatCannotBeReadIsAnError() {
        for (raw in listOf("5", "\"not json\"", "{", "\"[1]\"")) {
            val step = ConsoleScript.decode(raw) as ConsoleScript.Step.Done
            assertFalse(raw, step.outcome.ok)
        }
    }
}
