package com.whatcode.lsp

import com.whatcode.settings.TerminalSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LspCatalogTest {

    @Test
    fun idsAreUnique() {
        val ids = LspCatalog.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun everyServerLaunchesItsOwnProgramAndHasASourceForEachBackend() {
        for (d in LspCatalog.all) {
            assertEquals(d.id, d.binary, d.launch.first())
            for (b in TerminalSettings.Backend.values()) {
                assertTrue("${d.id} has no source for $b", d.sourcesFor(b).isNotEmpty())
                for (s in d.sourcesFor(b)) {
                    assertTrue("${d.id} has an empty package list", s.packages.isNotEmpty())
                    if (s.kind == InstallKind.GITHUB_RELEASE) assertTrue(s.asset.isNotEmpty() && '/' in s.packages[0])
                }
            }
        }
    }

    @Test
    fun builtinUsesApkNpmPipOrReleasesAndTermuxUsesPkgNpmPipOrReleases() {
        for (d in LspCatalog.all) {
            d.sourcesFor(TerminalSettings.Backend.BUILTIN).forEach { assertTrue(it.kind != InstallKind.PKG) }
            d.sourcesFor(TerminalSettings.Backend.TERMUX).forEach { assertTrue(it.kind != InstallKind.APK) }
        }
    }

    @Test
    fun serversForALanguageComeBestFirst() {
        assertEquals("typescript", LspCatalog.forLanguage("TypeScript").first().id)
        assertEquals(listOf("pylsp", "ty"), LspCatalog.forLanguage("Python").map { it.id })
        assertTrue(LspCatalog.forLanguage("Brainfuck").isEmpty())
    }

    @Test
    fun severalServersCanServeOneFile() {
        val ids = LspCatalog.forLanguage("TypeScript").map { it.id }
        assertTrue("eslint" in ids && "tailwind" in ids && "typescript" in ids)
    }

    @Test
    fun serversWithoutConfirmationAreListed() {
        val un = LspCatalog.unverified(TerminalSettings.Backend.BUILTIN).map { it.first.id }
        assertTrue("luau-lsp" in un)
        assertTrue("typescript" !in un)
    }
}
