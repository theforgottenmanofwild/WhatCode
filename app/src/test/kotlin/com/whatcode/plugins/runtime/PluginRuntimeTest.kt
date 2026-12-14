package com.whatcode.plugins.runtime

import com.whatcode.palette.Command
import com.whatcode.palette.CommandRegistry
import com.whatcode.plugins.PluginTestData
import com.whatcode.plugins.api.ApiResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/** The parts of the plugin runtime that need no engine. */
class PluginRuntimeTest {

    @Test
    fun theRateLimiterCountsOneSecond() {
        var time = 0L
        val limiter = CallRateLimiter(3) { time }
        assertTrue(limiter.record(3))
        time = 999
        assertFalse(limiter.record())
        time = 2_000
        assertTrue(limiter.record(3))
    }

    @Test
    fun aLimitOutOfRangeFallsBackToTheDefault() {
        assertEquals(PluginLimits.DEFAULT, LimitChoices(timeMs = 1, memoryMb = 100_000).resolve())
        assertEquals(64, LimitChoices(memoryMb = 64).resolve().memoryMb)
    }

    @Test
    fun theLogDropsItsOldestLines() {
        val logs = PluginLogs(capacity = 2, maxChars = 3)
        listOf("one", "two", "three").forEach { logs.add("a", LogKind.CONSOLE, LogLevel.INFO, it) }
        assertEquals(listOf("two", "thr… (cut)"), logs.entries("a").map { it.text })
    }

    @Test
    fun aMalformedOutboxIsAnError() {
        for (text in listOf("", "[]", "{}", """{"calls":[1]}""", """{"calls":[{"id":"x","m":"a"}]}""")) {
            assertThrows(PluginProtocol.Malformed::class.java) { PluginProtocol.parseOutbox(text) }
        }
    }

    @Test
    fun theSourcesOfPluginsCanBeTakenAway() {
        val registry = CommandRegistry()
        registry.register("menu") { listOf(Command("a", "A") {}) }
        registry.register("plugin:x") { listOf(Command("b", "B") {}) }
        registry.unregister("plugin:")
        assertEquals(listOf("a"), registry.commands().map { it.id })
    }

    @Test
    fun theSettingsCanNeverBeSteppedInto() {
        val registry = CommandRegistry()
        val ran = mutableListOf<String>()
        registry.register("menu") {
            listOf(Command("menu.new", "New") { ran.add("new") }, Command("menu.settings", "Settings") { ran.add("settings") })
        }
        registry.before = { command, _ -> ran.add("asked about ${command.id}") }
        registry.commands().forEach { it.run() }
        assertEquals(listOf("asked about menu.new", "settings"), ran)
    }

    @Test
    fun resultsHaveOneShape() {
        assertEquals(mapOf("ok" to true, "value" to 1), ApiResult.Ok(1).toJson())
        assertEquals(
            mapOf("ok" to false, "error" to mapOf("code" to "permission_denied", "message" to "no", "permission" to "net.fetch")),
            ApiResult.denied("net.fetch", "no").toJson(),
        )
    }

    @Test
    fun activationMatchesFilesByLanguageAndPattern() {
        val m = PluginTestData.parsed(PluginTestData.manifest(activation = """["onLanguage:python","onFilePattern:*.md"]"""))
        assertTrue(ActivationMatch.file(m, "/p/a.py", "Python"))
        assertTrue(ActivationMatch.file(m, "/p/docs/a.md", "Markdown"))
        assertFalse(ActivationMatch.file(m, "/p/a.kt", "Kotlin"))
        assertFalse(ActivationMatch.startup(m))
    }

    /** A library that was changed without its checksum, or built from an older source version, does not ship. */
    @Test
    fun thePrebuiltEngineMatchesItsChecksums() {
        val root = File("../js-engine")
        assertEquals(File(root, "VERSION").readText().trim(), File(root, "prebuilt/VERSION").readText().trim())
        for (arch in listOf("aarch64", "arm", "x86_64", "i686")) {
            val bytes = File(root, "prebuilt/$arch/libwcjs.so").readBytes()
            val hex = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            assertEquals(arch, File(root, "prebuilt/$arch/libwcjs.so.sha256").readText().substringBefore(' '), hex)
        }
    }
}
