package com.whatcode.plugins

import com.whatcode.plugins.PluginTestData.manifest
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionCatalogTest {

    private fun def(name: String) = PermissionCatalog.find(name)!!

    @Test
    fun theCatalogHasEveryPermissionOfTheBriefOnce() {
        val wanted = listOf(
            "editor.read", "editor.edit", "editor.events", "editor.intercept", "fs.read", "fs.write", "terminal.run",
            "net.fetch", "ui.commands", "ui.panels", "ui.keys", "ui.status", "ui.theme", "settings.read", "settings.write",
            "app.override", "ui.webview", "config.snippets", "config.tasks", "config.lsp", "editor.navigate", "editor.decorate",
            "editor.complete",
            "clipboard.read", "clipboard.write", "git.read", "git.write", "secrets", "notifications.post",
        )
        val names = PermissionCatalog.ALL.map { it.name }
        assertEquals(names.size, names.toSet().size)
        assertEquals(wanted.sorted(), names.sorted())
    }

    @Test
    fun everyPermissionHasWordsForThePerson() {
        for (d in PermissionCatalog.ALL) {
            val scope = PermissionCatalog.defaultScope(d) ?: listOf("example.com")
            assertTrue(d.name, d.title.isNotBlank())
            assertTrue(d.name, d.describe(scope).isNotBlank())
            // A permission that can be strong has a warning to show.
            val strong = d.alwaysStrong || d.strongChoices.isNotEmpty()
            if (strong) assertNotNull(d.name, d.warning)
        }
    }

    @Test
    fun theStrongSetIsTheOneTheBriefNames() {
        // Running commands, network access, reading or changing any open file.
        assertTrue(def("terminal.run").isStrong(listOf("git")))
        assertTrue(def("net.fetch").isStrong(listOf("api.github.com")))
        assertTrue(def("editor.read").isStrong(listOf("open")))
        assertTrue(def("editor.edit").isStrong(listOf("open")))
        // And what lets a plugin stop or replace what the app does, or start programs.
        assertTrue(def("editor.intercept").isStrong(emptyList()))
        assertTrue(def("app.override").isStrong(emptyList()))
        assertTrue(def("config.lsp").isStrong(emptyList()))
    }

    @Test
    fun narrowScopesAreNotStrong() {
        assertFalse(def("editor.read").isStrong(listOf("active")))
        assertFalse(def("editor.edit").isStrong(listOf("active")))
        assertFalse(def("fs.read").isStrong(listOf("project")))
        assertFalse(def("fs.write").isStrong(listOf("project")))
        assertFalse(def("ui.commands").isStrong(emptyList()))
        assertFalse(def("settings.read").isStrong(listOf("app")))
        assertTrue(def("settings.write").isStrong(listOf("app")))
        assertTrue(def("settings.write").warningFor(listOf("app"))!!.contains("start programs"))
    }

    @Test
    fun aWarningIsGivenOnlyWhenTheScopeIsStrong() {
        assertNull(def("editor.read").warningFor(listOf("active")))
        assertTrue(def("editor.read").warningFor(listOf("open"))!!.contains("every file"))
        assertTrue(def("net.fetch").warningFor(listOf("*"))!!.contains("any site"))
        assertFalse(def("net.fetch").warningFor(listOf("a.com"))!!.contains("any site"))
    }

    @Test
    fun aWiderScopeCoversANarrowerOne() {
        val read = def("editor.read")
        assertTrue(PermissionCatalog.covers(read, listOf("open"), "active"))
        assertTrue(PermissionCatalog.covers(read, listOf("open"), "open"))
        assertTrue(PermissionCatalog.covers(read, listOf("active"), "active"))
        assertFalse(PermissionCatalog.covers(read, listOf("active"), "open"))
        assertFalse(PermissionCatalog.covers(read, listOf("active"), "everything"))
        assertFalse(PermissionCatalog.covers(def("fs.read"), listOf("project"), "any"))
        assertEquals(listOf("project"), def("fs.write").choices)
    }

    @Test
    fun hostsMatchThemselvesAndTheSubdomainsOfAWildcard() {
        val net = def("net.fetch")
        assertTrue(PermissionCatalog.covers(net, listOf("api.github.com"), "api.github.com"))
        assertTrue(PermissionCatalog.covers(net, listOf("api.github.com"), "API.GitHub.com"))
        assertFalse(PermissionCatalog.covers(net, listOf("api.github.com"), "github.com"))
        assertFalse(PermissionCatalog.covers(net, listOf("github.com"), "evilgithub.com"))
        assertTrue(PermissionCatalog.covers(net, listOf("*.github.com"), "api.github.com"))
        assertFalse(PermissionCatalog.covers(net, listOf("*.github.com"), "github.com"))
        assertFalse(PermissionCatalog.covers(net, listOf("*.github.com"), "evilgithub.com"))
        assertTrue(PermissionCatalog.covers(net, listOf("*"), "anything.example"))
    }

    @Test
    fun programsMatchByName() {
        val run = def("terminal.run")
        assertTrue(PermissionCatalog.covers(run, listOf("git", "npm"), "npm"))
        assertFalse(PermissionCatalog.covers(run, listOf("git"), "rm"))
        assertTrue(PermissionCatalog.covers(run, listOf("*"), "rm"))
    }

    @Test
    fun hostAndProgramNamesAreChecked() {
        for (ok in listOf("a.com", "*.a.com", "*", "localhost", "a-b.c1.io")) assertTrue(ok, PermissionCatalog.validHost(ok))
        for (bad in listOf("", "A.com", "a.com/x", "http://a.com", "a.com:80", "-a.com", "a..com", "*.", "a b.com", "*.*.com")) {
            assertFalse(bad, PermissionCatalog.validHost(bad))
        }
        for (ok in listOf("git", "node.js", "g++", "*")) assertTrue(ok, PermissionCatalog.validProgram(ok))
        for (bad in listOf("", "/bin/sh", "rm -rf", "-rf", "a;b", "x".repeat(41))) assertFalse(bad, PermissionCatalog.validProgram(bad))
    }
}

class PluginReviewTest {

    private fun review(permissions: String, extra: String = "", willBuild: Boolean = false) =
        PluginReview.of(PluginTestData.parsed(manifest(permissions = permissions, extra = extra)), willBuild)

    private val mixed = """[
        {"name":"ui.keys","mode":"slack","reason":"a"},
        {"name":"editor.read","scope":"active","mode":"strict","reason":"b"},
        {"name":"net.fetch","scope":["a.com"],"mode":"slack","reason":"c"},
        {"name":"ui.status","mode":"strict","reason":"d","risky":true},
        {"name":"terminal.run","scope":["git"],"mode":"strict","reason":"e"}
    ]"""

    @Test
    fun permissionsAreSplitByModeAndStrongOnesComeFirst() {
        val r = review(mixed)
        assertEquals(listOf("terminal.run", "ui.status", "editor.read"), r.required.map { it.name })
        assertEquals(listOf("net.fetch", "ui.keys"), r.optional.map { it.name })
    }

    @Test
    fun aDeveloperMarkIsNotAStrongWarning() {
        val r = review(mixed)
        val status = r.required.first { it.name == "ui.status" }
        assertFalse(status.strong)
        assertNull(status.warning)
        assertEquals(MARKED_RISKY, status.riskyNote)
        assertTrue(status.permission.risky)
        assertEquals(listOf("terminal.run", "net.fetch"), r.strong.map { it.name })
    }

    @Test
    fun theSummaryCountsTheStrongWarnings() {
        assertEquals("It asks for 5 permissions, 2 with a strong warning.", review(mixed).summary())
        assertEquals("It asks for no permissions.", review("[]").summary())
        assertEquals(
            "It asks for 1 permission, none with a strong warning.",
            review("""[{"name":"ui.keys","mode":"strict","reason":"a"}]""").summary(),
        )
    }

    @Test
    fun aPluginThatIsBuiltAlsoRunsCommands() {
        val build = ""","source":{"kind":"build","build":"npm run build"}"""
        val plain = review("[]", build)
        assertNull(plain.buildCommand)
        assertFalse(plain.hasStrong)
        val built = review("[]", build, willBuild = true)
        assertEquals("npm run build", built.buildCommand)
        assertTrue(built.hasStrong)
        assertEquals(listOf("terminal.run"), built.required.map { it.name })
        assertEquals(listOf("npm"), built.required.single().permission.scope)
        // A plugin that already declares it is not shown it twice.
        val declared = review("""[{"name":"terminal.run","scope":["npm"],"mode":"strict","reason":"x"}]""", build, willBuild = true)
        assertEquals(1, declared.all.size)
    }

    @Test
    fun theReviewSaysWhenThePluginStarts() {
        val m = PluginTestData.parsed(
            manifest(
                activation = """["onStartup","onCommand:todo.list","onLanguage:python","onFilePattern:*.md","onEvent:file.saved"]""",
                permissions = """[{"name":"ui.commands","mode":"strict","reason":"r"},{"name":"editor.events","mode":"strict","reason":"r"}]""",
                extra = ""","commands":[{"id":"todo.list","title":"List the TODOs"}]""",
            ),
        )
        assertEquals(
            listOf(
                "When WhatCode starts",
                "When the command \"List the TODOs\" is run",
                "When a python file is opened",
                "When a file that matches *.md is opened",
                "When a file is saved",
            ),
            m.whenItStarts(),
        )
    }

    // ------------------------------------------------------------------ the gate

    private fun plugin(state: PluginState = PluginState("1.2.0"), permissions: String = mixed) =
        InstalledPlugin(PluginTestData.parsed(manifest(permissions = permissions)), state, File("."))

    @Test
    fun aPermissionThatIsNotDeclaredIsNeverAllowed() {
        val g = PermissionGate.check(plugin(), "fs.write") as Gate.Denied
        assertEquals(DenyReason.NOT_DECLARED, g.reason)
        assertTrue(g.message.contains("fs.write"))
    }

    @Test
    fun aSwitchedOffPluginAllowsNothing() {
        val g = PermissionGate.check(plugin(PluginState("1.2.0", enabled = false)), "ui.keys") as Gate.Denied
        assertEquals(DenyReason.PLUGIN_OFF, g.reason)
    }

    @Test
    fun aSlackPermissionCanBeSwitchedOffAndAStrictOneCannot() {
        val off = plugin(PluginState("1.2.0", slackOff = setOf("ui.keys", "editor.read")))
        assertEquals(DenyReason.SWITCHED_OFF, (PermissionGate.check(off, "ui.keys") as Gate.Denied).reason)
        // "editor.read" is strict: a stray entry in the state file does not switch it off.
        assertTrue(PermissionGate.check(off, "editor.read") is Gate.Allowed)
    }

    @Test
    fun aRiskyPermissionNeedsApprovalOnItsFirstUseOnly() {
        val first = PermissionGate.check(plugin(), "terminal.run")
        assertEquals("terminal.run", (first as Gate.NeedsApproval).permission.name)
        assertTrue(PermissionGate.check(plugin(PluginState("1.2.0", firstUse = setOf("terminal.run"))), "terminal.run") is Gate.Allowed)
        // One that the developer marked needs it too; an ordinary one does not.
        assertTrue(PermissionGate.check(plugin(), "ui.status") is Gate.NeedsApproval)
        assertTrue(PermissionGate.check(plugin(), "editor.read") is Gate.Allowed)
    }

    @Test
    fun aSwitchedOffRiskyPermissionIsDeniedBeforeItIsAskedAbout() {
        val g = PermissionGate.check(plugin(PluginState("1.2.0", slackOff = setOf("net.fetch"))), "net.fetch")
        assertTrue(g is Gate.Denied)
    }

    @Test
    fun `a page of a plugin's own carries the strong warning`() {
        val page = PermissionCatalog.ALL.first { it.name == "ui.webview" }
        assertTrue(page.isStrong(emptyList()))
        assertTrue(page.warningFor(emptyList()).orEmpty().contains("internet"))
    }

    @Test
    fun aSettingsScopeCoversOnlyItsSections() {
        for (name in listOf("settings.read", "settings.write")) {
            val def = PermissionCatalog.find(name)!!
            org.junit.Assert.assertEquals(listOf("app"), PermissionCatalog.defaultScope(def))
            org.junit.Assert.assertTrue(PermissionCatalog.covers(def, listOf("app"), "terminal"))
            org.junit.Assert.assertTrue(PermissionCatalog.covers(def, listOf("appearance"), "appearance"))
            org.junit.Assert.assertFalse(PermissionCatalog.covers(def, listOf("appearance"), "terminal"))
            org.junit.Assert.assertFalse(PermissionCatalog.covers(def, listOf("appearance"), "app"))
        }
    }
}
