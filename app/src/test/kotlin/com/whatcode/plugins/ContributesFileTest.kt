package com.whatcode.plugins

import com.whatcode.editor.SyntaxRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The `contributes` block of a manifest: themes, snippets, tasks and language servers, each behind its permission. */
class ContributesFileTest {

    private fun perm(name: String) = """{"name":"$name","mode":"strict","reason":"r"}"""

    private fun parse(contributes: String, vararg permissions: String): ParsedManifest {
        val list = permissions.joinToString(",", "[", "]") { perm(it) }
        return PluginManifestFile.parse(PluginTestData.manifest(permissions = list, extra = ""","contributes":$contributes"""))
    }

    private fun ok(contributes: String, vararg permissions: String): Contributions {
        val p = parse(contributes, *permissions)
        assertNotNull(p.error, p.manifest)
        return p.manifest!!.contributes
    }

    private fun bad(contributes: String, vararg permissions: String): String {
        val p = parse(contributes, *permissions)
        assertNull("it should be refused: $contributes", p.manifest)
        return p.error!!
    }

    @Test
    fun aManifestWithoutContributesBringsNothing() {
        val p = PluginManifestFile.parse(PluginTestData.manifest())
        assertTrue(p.manifest!!.contributes.isEmpty)
        assertEquals(0, ok("{}", "editor.read").themes.size)
    }

    @Test
    fun eachKindNeedsItsPermission() {
        val theme = """{"themes":[{"id":"o","name":"O","accent":"#176EB5"}]}"""
        val snippet = """{"snippets":[{"prefix":"tl","body":"x"}]}"""
        val task = """{"tasks":[{"name":"Lint","command":"make lint"}]}"""
        val server = """{"servers":[{"id":"s","name":"S","languages":["Python"],"command":["my-ls"]}]}"""
        assertTrue(bad(theme, "editor.read").contains("ui.theme"))
        assertTrue(bad(snippet, "editor.read").contains("config.snippets"))
        assertTrue(bad(task, "editor.read").contains("config.tasks"))
        assertTrue(bad(server, "editor.read").contains("config.lsp"))
        assertFalse(ok(theme, "ui.theme").isEmpty)
        assertFalse(ok(snippet, "config.snippets").isEmpty)
        assertFalse(ok(task, "config.tasks").isEmpty)
        assertFalse(ok(server, "config.lsp").isEmpty)
    }

    @Test
    fun contributesMustBeAnObjectOfLists() {
        assertTrue(bad("[]", "ui.theme").contains("object"))
        assertTrue(bad("""{"themes":{}}""", "ui.theme").contains("list"))
        assertTrue(bad("""{"snippets":"x"}""", "config.snippets").contains("list"))
    }

    // ------------------------------------------------------------------ themes

    @Test
    fun aThemeHasAccentsAndSyntaxColours() {
        val t = ok(
            """{"themes":[{"id":"ocean","name":"Ocean","accent":{"light":"#176EB5","dark":"#65B2F7"},
               "syntax":{"light":{"keyword":"#0451A5"},"dark":{"keyword":"#569CD6","string":"#CE9178"}}}]}""",
            "ui.theme",
        ).themes.single()
        assertEquals("ocean", t.id)
        assertEquals(0xFF176EB5.toInt(), t.accentLight)
        assertEquals(0xFF65B2F7.toInt(), t.accentDark)
        assertEquals(mapOf(SyntaxRole.KEYWORD to 0xFF0451A5.toInt()), t.syntaxLight)
        assertEquals(0xFFCE9178.toInt(), t.syntaxDark[SyntaxRole.STRING])
    }

    @Test
    fun oneColourServesBothThemes() {
        val t = ok("""{"themes":[{"id":"a","name":"A","accent":"#176EB5","syntax":{"keyword":"#0451A5"}}]}""", "ui.theme").themes.single()
        assertEquals(t.accentLight, t.accentDark)
        assertEquals(t.syntaxLight, t.syntaxDark)
        assertEquals(1, t.syntaxLight.size)
    }

    @Test
    fun aThemeCanBeOnlyColoursOfCode() {
        val t = ok("""{"themes":[{"id":"a","name":"A","syntax":{"comment":"#008000"}}]}""", "ui.theme").themes.single()
        assertNull(t.accentLight)
        assertNull(t.accentDark)
    }

    @Test
    fun aThemeThatCannotBeUsedSaysWhy() {
        fun theme(body: String) = """{"themes":[{"id":"a","name":"A"$body}]}"""
        assertTrue(bad(theme(""), "ui.theme").contains("no accent and no syntax"))
        assertTrue(bad(theme(""","accent":"red""""), "ui.theme").contains("not a colour"))
        assertTrue(bad(theme(""","accent":"#FFF""""), "ui.theme").contains("not a colour"))
        assertTrue(bad(theme(""","accent":5"""), "ui.theme").contains("accent"))
        assertTrue(bad(theme(""","accent":{"light":"#176EB5","mid":"#000000"}"""), "ui.theme").contains("\"light\" and \"dark\""))
        assertTrue(bad(theme(""","syntax":{"nonesuch":"#000000"}"""), "ui.theme").contains("no kind of code called"))
        assertTrue(bad(theme(""","syntax":{"keyword":"blue"}"""), "ui.theme").contains("keyword"))
        assertTrue(bad("""{"themes":[{"id":"has space","name":"A","accent":"#176EB5"}]}""", "ui.theme").contains("id"))
        assertTrue(bad("""{"themes":[{"id":"a","name":"A\nB","accent":"#176EB5"}]}""", "ui.theme").contains("line break"))
        assertTrue(bad("""{"themes":[{"id":"a","name":"A\u202EB","accent":"#176EB5"}]}""", "ui.theme").contains("control character"))
        assertTrue(bad("""{"themes":[{"id":"a","name":"A","accent":"#176EB5"},{"id":"a","name":"B","accent":"#000000"}]}""", "ui.theme").contains("Two themes"))
    }

    @Test
    fun thereIsALimitOnThemes() {
        val many = (1..ContributesFile.MAX_THEMES + 1).joinToString(",") { """{"id":"t$it","name":"T","accent":"#176EB5"}""" }
        assertTrue(bad("""{"themes":[$many]}""", "ui.theme").contains("more than"))
    }

    // ------------------------------------------------------------------ snippets

    @Test
    fun snippetsGoThroughTheSameChecksAsThePersonsOwn() {
        val s = ok(
            """{"snippets":[{"prefix":"tl","name":"Todo line","body":"// TODO: ${'$'}1","lang":"Python"},{"prefix":"x","body":"y"}]}""",
            "config.snippets",
        ).snippets
        assertEquals(listOf("tl", "x"), s.map { it.prefix })
        assertEquals("Python", s[0].lang)
        // A snippet without a name is named after its word, and one without a language is for every language.
        assertEquals("x", s[1].name)
        assertNull(s[1].lang)
        assertTrue(bad("""{"snippets":[{"prefix":"a b","body":"y"}]}""", "config.snippets").contains("snippets[0]"))
        assertTrue(bad("""{"snippets":[{"prefix":"a","body":""}]}""", "config.snippets").contains("snippets[0]"))
        assertTrue(bad("""{"snippets":[{"prefix":"a","body":"y","lang":"Nonesuch"}]}""", "config.snippets").contains("language"))
        assertTrue(bad("""{"snippets":[{"prefix":"a","body":"y"},{"prefix":"a","body":"z"}]}""", "config.snippets").contains("snippets[1]"))
        assertTrue(bad("""{"snippets":[{"prefix":"a"}]}""", "config.snippets").contains("body"))
    }

    // ------------------------------------------------------------------ tasks

    @Test
    fun tasksAreReadLikeThoseOfATasksFile() {
        val t = ok("""{"tasks":[{"name":"Lint","command":"make lint","run":"background"},{"name":"Test","command":"make test","cwd":"sub"}]}""", "config.tasks").tasks
        assertEquals(listOf("Lint", "Test"), t.map { it.name })
        assertTrue(t[0].background)
        assertEquals("sub", t[1].cwd)
        assertTrue(bad("""{"tasks":[{"name":"Lint"}]}""", "config.tasks").contains("contributes.tasks"))
        assertTrue(bad("""{"tasks":[{"name":"A","command":"x","cwd":"/etc"}]}""", "config.tasks").contains("inside the project"))
        assertTrue(bad("""{"tasks":[{"name":"A","command":"x"},{"name":"A","command":"y"}]}""", "config.tasks").contains("Two tasks"))
    }

    // ------------------------------------------------------------------ servers

    @Test
    fun aServerIsACommandLineForALanguage() {
        val s = ok(
            """{"servers":[{"id":"py","name":"My server","languages":["Python","JavaScript"],"rootMarkers":["pyproject.toml"],
               "command":["my-ls","--stdio"],"description":"Checks code","looseFiles":true}]}""",
            "config.lsp",
        ).servers.single()
        assertEquals(listOf("my-ls", "--stdio"), s.command)
        assertEquals(setOf("Python", "JavaScript"), s.languages)
        assertTrue(s.looseFiles)
        val def = s.toDef("plugin:com.example:py")
        assertEquals("plugin:com.example:py", def.id)
        assertEquals("my-ls", def.binary)
        assertEquals(listOf("my-ls", "--stdio"), def.launch)
        // The app cannot install it, and it is not run over SSH.
        assertTrue(def.external)
        assertTrue(def.sources.isEmpty())
    }

    @Test
    fun aServerThatCannotBeUsedSaysWhy() {
        fun server(body: String) = """{"servers":[{"id":"s","name":"S","languages":["Python"],"command":["my-ls"]$body}]}"""
        assertTrue(bad("""{"servers":[{"id":"s","name":"S","languages":["Python"],"command":["/usr/bin/my-ls"]}]}""", "config.lsp").contains("name of a program"))
        assertTrue(bad("""{"servers":[{"id":"s","name":"S","languages":["Python"],"command":["*"]}]}""", "config.lsp").contains("name of a program"))
        assertTrue(bad("""{"servers":[{"id":"s","name":"S","languages":["Python"],"command":[]}]}""", "config.lsp").contains("empty"))
        assertTrue(bad("""{"servers":[{"id":"s","name":"S","command":["x"]}]}""", "config.lsp").contains("languages"))
        assertTrue(bad("""{"servers":[{"id":"s","name":"S","languages":["Python"]}]}""", "config.lsp").contains("command"))
        assertTrue(bad(server(""","looseFiles":"yes""""), "config.lsp").contains("looseFiles"))
        assertTrue(bad(server(""","rootMarkers":["a/b"]"""), "config.lsp").contains("file name"))
        assertTrue(bad(server(""","rootMarkers":[".."]"""), "config.lsp").contains("file name"))
        assertTrue(bad("""{"servers":[{"id":"s","name":"S","languages":["Python"],"command":["x","a\nb"]}]}""", "config.lsp").contains("control character"))
        assertTrue(bad("""{"servers":[{"id":"s","name":"S","languages":["Python"],"command":["x"]},{"id":"s","name":"T","languages":["Python"],"command":["y"]}]}""", "config.lsp").contains("Two servers"))
    }
}
