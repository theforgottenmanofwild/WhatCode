package com.whatcode.plugins

import com.whatcode.plugins.PluginTestData.manifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginManifestFileTest {

    private fun error(text: String): String {
        val p = PluginManifestFile.parse(text)
        assertNull("it should not be accepted", p.manifest)
        return p.error!!
    }

    private fun perm(json: String) = PluginTestData.parsed(manifest(permissions = "[$json]")).permissions.single()

    @Test
    fun theSketchOfTheBriefCanBeRead() {
        val m = PluginTestData.parsed(
            """
            {
              "id": "com.example.todo-lens", "name": "Todo Lens", "version": "1.2.0", "api": 1, "main": "main.js",
              "activation": ["onCommand:todo.list", "onLanguage:python", "onEvent:file.saved"],
              "commands": [{"id": "todo.list", "title": "List the TODOs"}],
              "permissions": [
                { "name": "ui.commands", "mode": "strict", "reason": "Adds a command" },
                { "name": "editor.events", "scope": "active", "mode": "strict", "reason": "Rescans when saved" },
                { "name": "editor.read", "scope": "open", "mode": "strict", "reason": "Finds TODO comments" },
                { "name": "net.fetch", "scope": ["api.github.com"], "mode": "slack", "reason": "Links to issues" }
              ],
              "autoUpdate": true,
              "source": { "kind": "release" }
            }
            """,
        )
        assertEquals("com.example.todo-lens", m.id)
        assertEquals(
            listOf(Activation.Command("todo.list"), Activation.Language("python"), Activation.Event("file.saved")),
            m.activation,
        )
        assertEquals(listOf("api.github.com"), m.permission("net.fetch")!!.scope)
        assertEquals(PermissionMode.SLACK, m.permission("net.fetch")!!.mode)
        assertEquals(SourceKind.RELEASE, m.source.kind)
        assertTrue(m.autoUpdate)
    }

    @Test
    fun whatIsLeftOutHasADefault() {
        val m = PluginTestData.parsed(manifest(permissions = "[]"))
        assertTrue(m.autoUpdate)
        assertEquals(PluginSource(SourceKind.RELEASE, null), m.source)
        assertEquals("", m.description)
        assertTrue(m.commands.isEmpty())
    }

    @Test
    fun aScopeThatIsLeftOutIsTheNarrowest() {
        assertEquals(listOf("active"), perm("""{"name":"editor.read","mode":"strict","reason":"r"}""").scope)
        assertEquals(listOf("project"), perm("""{"name":"fs.write","mode":"slack","reason":"r"}""").scope)
        assertTrue(perm("""{"name":"ui.keys","mode":"slack","reason":"r"}""").scope.isEmpty())
    }

    @Test
    fun aListScopeMustBeGiven() {
        assertTrue(error(manifest(permissions = """[{"name":"net.fetch","mode":"strict","reason":"r"}]""")).contains("needs a scope"))
        assertTrue(error(manifest(permissions = """[{"name":"terminal.run","scope":[],"mode":"strict","reason":"r"}]""")).contains("empty"))
    }

    @Test
    fun aSingleHostMayBeWrittenAsText() {
        assertEquals(listOf("example.com"), perm("""{"name":"net.fetch","scope":"example.com","mode":"strict","reason":"r"}""").scope)
    }

    @Test
    fun anUnknownPermissionIsRefusedSoItCannotGoUnseen() {
        val e = error(manifest(permissions = """[{"name":"fs.everything","mode":"strict","reason":"r"}]"""))
        assertTrue(e, e.contains("no permission called"))
    }

    @Test
    fun aPermissionNeedsAModeAndAReason() {
        assertTrue(error(manifest(permissions = """[{"name":"ui.keys","reason":"r"}]""")).contains("mode"))
        assertTrue(error(manifest(permissions = """[{"name":"ui.keys","mode":"maybe","reason":"r"}]""")).contains("mode"))
        assertTrue(error(manifest(permissions = """[{"name":"ui.keys","mode":"strict"}]""")).contains("reason"))
    }

    @Test
    fun aPermissionIsListedOnce() {
        val twice = """[{"name":"ui.keys","mode":"strict","reason":"a"},{"name":"ui.keys","mode":"slack","reason":"b"}]"""
        assertTrue(error(manifest(permissions = twice)).contains("twice"))
    }

    @Test
    fun scopesAreChecked() {
        assertTrue(error(manifest(permissions = """[{"name":"editor.read","scope":"all","mode":"strict","reason":"r"}]""")).contains("one of active, open"))
        assertTrue(error(manifest(permissions = """[{"name":"ui.keys","scope":"x","mode":"strict","reason":"r"}]""")).contains("does not take a scope"))
        assertTrue(error(manifest(permissions = """[{"name":"net.fetch","scope":["https://a.com/x"],"mode":"strict","reason":"r"}]""")).contains("host name"))
        assertTrue(error(manifest(permissions = """[{"name":"terminal.run","scope":["/bin/sh"],"mode":"strict","reason":"r"}]""")).contains("program name"))
    }

    @Test
    fun theRiskyFlagIsKept() {
        assertTrue(perm("""{"name":"ui.keys","mode":"strict","reason":"r","risky":true}""").markedRisky)
        assertTrue(error(manifest(permissions = """[{"name":"ui.keys","mode":"strict","reason":"r","risky":"yes"}]""")).contains("risky"))
    }

    @Test
    fun theIdIsAlsoAFolderNameSoItCannotHoldAnythingElse() {
        for (bad in listOf("todo", "../evil.plugin", "com.Example.x", "a/b.c", "com.example.", ".com.example", "com..example", "com.exa mple")) {
            assertNull(bad, PluginManifestFile.parse(manifest(id = bad)).manifest)
        }
        assertNotNull(PluginManifestFile.parse(manifest(id = "a.b")).manifest)
    }

    @Test
    fun theVersionAndTheApiAreChecked() {
        assertTrue(error(manifest(version = "1.2")).contains("version"))
        assertTrue(error(manifest().replace("\"api\":1", "\"api\":2")).contains("Update WhatCode"))
        assertTrue(error(manifest().replace("\"api\":1", "\"api\":0")).contains("api"))
        assertTrue(error(manifest().replace("\"api\":1,", "")).contains("api"))
    }

    @Test
    fun theMainFileStaysInsideThePlugin() {
        for (bad in listOf("../main.js", "/main.js", "a\\\\b.js", "src//m.js", "main.txt")) {
            assertNull(bad, PluginManifestFile.parse(manifest().replace("\"main.js\"", "\"$bad\"")).manifest)
        }
        assertEquals("src/main.js", PluginTestData.parsed(manifest().replace("\"main.js\"", "\"./src/main.js\"")).main)
    }

    @Test
    fun aPluginThatNeverStartsIsRefused() {
        assertTrue(error(manifest(activation = "[]")).contains("never start"))
        assertTrue(error(manifest().replace("\"activation\":[\"onStartup\"],", "")).contains("activation"))
        assertTrue(error(manifest(activation = """["onSunday"]""")).contains("not an activation event"))
    }

    @Test
    fun anEventNeedsItsPermissionAndAKnownName() {
        assertTrue(error(manifest(activation = """["onEvent:file.saved"]""")).contains("editor.events"))
        val events = """[{"name":"editor.events","mode":"strict","reason":"r"}]"""
        assertTrue(error(manifest(activation = """["onEvent:file.exploded"]""", permissions = events)).contains("There is no event"))
        assertNotNull(PluginManifestFile.parse(manifest(activation = """["onEvent:text.changed"]""", permissions = events)).manifest)
    }

    @Test
    fun aCommandNeedsItsListingAndItsPermission() {
        val cmds = ""","commands":[{"id":"a.b","title":"A"}]"""
        assertTrue(error(manifest(activation = """["onCommand:a.b"]""")).contains("does not list"))
        assertTrue(error(manifest(extra = cmds)).contains("ui.commands"))
        val ok = """[{"name":"ui.commands","mode":"strict","reason":"r"}]"""
        assertEquals(listOf(PluginCommand("a.b", "A")), PluginTestData.parsed(manifest(permissions = ok, extra = cmds)).commands)
        assertTrue(error(manifest(permissions = ok, extra = ""","commands":[{"id":"a","title":"A"},{"id":"a","title":"B"}]""")).contains("Two commands"))
    }

    @Test
    fun aBuildNeedsItsCommand() {
        assertTrue(error(manifest(extra = ""","source":{"kind":"build"}""")).contains("source.build"))
        val m = PluginTestData.parsed(manifest(extra = ""","source":{"kind":"build","build":"npm run build"}"""))
        assertEquals(PluginSource(SourceKind.BUILD, "npm run build"), m.source)
        assertTrue(error(manifest(extra = ""","source":{"kind":"magic"}""")).contains("release"))
    }

    @Test
    fun textThatTurnsTheReviewRoundIsRefused() {
        assertNull(PluginManifestFile.parse(manifest().replace("Todo Lens", "Todo \u202Egnissim")).manifest)
        assertNull(PluginManifestFile.parse(manifest().replace("Todo Lens", "Todo\\nLens")).manifest)
        assertNull(PluginManifestFile.parse(manifest(permissions = """[{"name":"ui.keys","mode":"strict","reason":"a\nb"}]""")).manifest)
    }

    @Test
    fun sizesAreCapped() {
        assertTrue(error(manifest().replace("Todo Lens", "x".repeat(61))).contains("60"))
        assertTrue(error(manifest(permissions = """[{"name":"ui.keys","mode":"strict","reason":"${"r".repeat(201)}"}]""")).contains("200"))
        assertTrue(error("{" + " ".repeat(PluginManifestFile.MAX_BYTES) + "}").contains("longer"))
    }

    @Test
    fun readableErrorsForWhatIsNotAManifest() {
        assertTrue(error("not json").contains("not valid JSON"))
        assertTrue(error("[]").contains("object"))
        assertTrue(error("{}").contains("\"id\" is missing"))
    }

    @Test
    fun aByteOrderMarkIsAllowedAndOtherKeysAreLeftAlone() {
        assertNotNull(PluginManifestFile.parse("\uFEFF" + manifest(extra = ""","futureThing":{"a":1}""")).manifest)
    }

    @Test
    fun tagsAreCleaned() {
        val m = PluginTestData.parsed(manifest(extra = ""","tags":["Todo","todo","lint"]"""))
        assertEquals(listOf("todo", "lint"), m.tags)
        assertFalse(PluginManifestFile.parse(manifest(extra = ""","tags":["a b"]""")).error == null)
    }
}
