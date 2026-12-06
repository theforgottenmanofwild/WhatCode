package com.whatcode.lsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the editor needs from real servers: snippets, replaced stretches, quirks, loose files and the status words. */
class LspBehaviourTest {

    @Test
    fun aSnippetPutsTheCursorAtItsFirstStop() {
        assertEquals("color: ;" to 7, Lsp.snippet("color: \$0;"))
        assertEquals("f(a, b)" to 2, Lsp.snippet("f(\${1:a}, \${2:b})\$0"))
        assertEquals("<div></div>" to 5, Lsp.snippet("<div>\$0</div>"))
        assertEquals("plain" to null, Lsp.snippet("plain"))
    }

    @Test
    fun aSuggestionSaysWhatItReplaces() {
        val entry = Lsp.completions(
            listOf(
                mapOf(
                    "label" to "background-color", "insertTextFormat" to 2,
                    "textEdit" to mapOf(
                        "range" to mapOf("start" to mapOf("line" to 1, "character" to 2), "end" to mapOf("line" to 1, "character" to 8)),
                        "newText" to "background-color: \$0;",
                    ),
                ),
            ),
        ).single()
        assertEquals("background-color: ;", entry.insert)
        assertEquals(18, entry.insertCursor)
        val text = "a {\n  back-g"
        assertEquals(6, CompletionEdits.start(text, text.length, 11, entry.replaceLine, entry.replaceChar))
        // Another line, or a place after the cursor, is not believed.
        assertEquals(11, CompletionEdits.start(text, text.length, 11, 0, 0))
        assertEquals(11, CompletionEdits.start(text, text.length, 11, 1, 40))
        assertEquals(11, CompletionEdits.start(text, text.length, 11, -1, -1))
    }

    @Test
    fun theFormattingServersAreAskedToFormat() {
        assertEquals(mapOf("provideFormatter" to true), ServerQuirks.initOptions("css", null))
        assertEquals(mapOf("provideFormatter" to false, "x" to 1), ServerQuirks.initOptions("json", mapOf("provideFormatter" to false, "x" to 1)))
        // A server with nothing to be told gets exactly what the person typed, which may be nothing.
        assertNull(ServerQuirks.initOptions("pyright", null))
        assertEquals(mapOf("a" to 1), ServerQuirks.initOptions("pyright", mapOf("a" to 1)))
        assertEquals(emptyMap<String, Any?>(), ServerQuirks.configuration("css", "/p"))
        assertEquals("on", (ServerQuirks.configuration("eslint", "/p") as Map<*, *>)["validate"])
    }

    @Test
    fun aReportOfProblemsIsRead() {
        val range = mapOf("start" to mapOf("line" to 0, "character" to 0), "end" to mapOf("line" to 0, "character" to 3))
        val list = Lsp.diagnosticReport("file:///a", mapOf("kind" to "full", "items" to listOf(mapOf("range" to range, "message" to "no var"))))
        assertEquals("no var", list!!.single().message)
        assertNull(Lsp.diagnosticReport("file:///a", mapOf("kind" to "unchanged")))
        assertEquals(1, Lsp.highlights(listOf(mapOf("range" to range))).size)
    }

    @Test
    fun aFileInNoProjectStartsOnlyTheServersThatCanWorkOnIt() {
        val started = ArrayList<String>()
        var loose = true
        fun scheduler() = LspScheduler(
            servers = { LspCatalog.all.map { it.spec } },
            enabled = { true },
            roots = LspRoots({ emptySet() }, null as String?),
            launcher = object : LspScheduler.Launcher {
                override fun start(key: LspScheduler.Key, spec: ServerSpec, callbacks: LspScheduler.Callbacks): LspScheduler.Handle {
                    started.add("${key.serverId} ${key.root}")
                    return object : LspScheduler.Handle {
                        override fun stop() {}
                    }
                }
            },
            limits = { LspScheduler.Limits(16, -1, true) },
            startTimeoutMs = { 1000 },
            now = { 0 },
            loose = { loose },
        )
        scheduler().fileShown("file:///w/a.ts", "/w/a.ts", "TypeScript")
        assertTrue("typescript /w" in started)
        assertTrue(started.none { it.startsWith("eslint") || it.startsWith("tailwind") })
        started.clear()
        loose = false
        scheduler().fileShown("file:///w/a.ts", "/w/a.ts", "TypeScript")
        assertTrue(started.none { it.startsWith("typescript") })
    }

    @Test
    fun theStatusSaysWhatToDo() {
        val ts = { installed: Boolean, enabled: Boolean -> LspHealth.Server("typescript", "TS", installed, enabled) }
        val other = LspHealth.Server("eslint", "ESLint", false, true)
        assertEquals(LspHealth.Kind.SETUP, LspHealth.diagnose(LspHealth.Input("TypeScript", servers = listOf(ts(false, true)))).kind)
        // Switching the installed one on again is nearer than installing another.
        val off = LspHealth.diagnose(LspHealth.Input("TypeScript", servers = listOf(ts(true, false), other)))
        assertEquals(LspHealth.Kind.OFF, off.kind)
        assertEquals("typescript", off.serverId)
        assertEquals(LspHealth.Kind.NONE, LspHealth.diagnose(LspHealth.Input("Plain text")).kind)
        assertEquals(
            "LSP: no path",
            LspHealth.diagnose(LspHealth.Input("TypeScript", servers = listOf(ts(true, true)), hasPath = false)).label,
        )
    }
}
