package com.whatcode.plugins.sdk

import com.whatcode.lsp.Json
import com.whatcode.plugins.PermissionCatalog
import com.whatcode.plugins.PluginManifestFile
import com.whatcode.plugins.api.ApiError
import com.whatcode.plugins.api.EditorEvent
import com.whatcode.plugins.runtime.Hook
import com.whatcode.plugins.runtime.JsStatus
import com.whatcode.plugins.runtime.NativeJsEngine
import com.whatcode.plugins.runtime.PluginLimits
import com.whatcode.plugins.ui.ButtonKind
import com.whatcode.plugins.ui.TextStyle
import com.whatcode.plugins.ui.Tone
import com.whatcode.plugins.ui.UiParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier

/**
 * The TypeScript definitions (plugin-sdk/whatcode.d.ts) must say what the app does. Each name list in them is compared
 * with the list the app itself uses, and every member of `whatcode` is compared with the script that builds the plugin's
 * world (assets/plugins/prelude.js), read as text so that this runs everywhere, and again by running that script where
 * the engine loads, so that the reading of the text cannot drift from what runs. A change to the API fails here until
 * the definitions follow.
 */
class PluginSdkTypesTest {

    private val dts = File("../plugin-sdk/whatcode.d.ts").readText()
    private val prelude = File("src/main/assets/plugins/prelude.js").readText()
    private val dtsLines = dts.lines()

    // ------------------------------------------------------------------ reading the definitions

    /** The string literals of `type [name] = "a" | "b";`. */
    private fun union(name: String): Set<String> {
        val start = dtsLines.indexOfFirst { it.startsWith("  type $name =") }
        assertTrue("type $name is not in the definitions", start >= 0)
        val text = StringBuilder()
        var i = start
        while (true) {
            text.append(dtsLines[i]).append(' ')
            if (dtsLines[i].trimEnd().endsWith(";")) break
            i++
        }
        return Regex("\"([^\"]+)\"").findAll(text.substring(text.indexOf("=") + 1)).map { it.groupValues[1] }.toSet()
    }

    /** The names of the members of `interface [name]`: the lines at its own depth, with or without quotes, optional or not. */
    private fun members(name: String): List<String> {
        val start = dtsLines.indexOfFirst { it.startsWith("  interface $name ") || it.startsWith("  interface $name<") }
        assertTrue("interface $name is not in the definitions", start >= 0)
        val end = (start + 1 until dtsLines.size).first { dtsLines[it] == "  }" }
        val member = Regex("^ {4}(?:readonly )?\"?([A-Za-z0-9_.]+)\"?\\??[:(<]")
        return dtsLines.subList(start + 1, end).mapNotNull { member.find(it)?.groupValues?.get(1) }
    }

    // ------------------------------------------------------------------ reading the prelude

    /** The members of the object literal that starts at the line that begins with [header], at the depth just below it. */
    private fun literal(header: String, depth: Int): List<String> {
        val lines = prelude.lines()
        val start = lines.indexOfFirst { it.startsWith(header) }
        assertTrue("$header is not in the prelude", start >= 0)
        val indent = " ".repeat(depth)
        val close = Regex("^ {${depth - 2}}\\}[;,]?$")
        val end = (start + 1 until lines.size).first { close.matches(lines[it]) }
        val key = Regex("^$indent([A-Za-z]+):")
        return lines.subList(start + 1, end).mapNotNull { key.find(it)?.groupValues?.get(1) }
    }

    private val namespaces = mapOf(
        "permissions" to "PermissionsApi", "commands" to "CommandsApi", "editor" to "EditorApi", "hooks" to "HooksApi",
        "ui" to "UiApi", "fs" to "FsApi", "net" to "NetApi",
        "terminal" to "TerminalApi", "clipboard" to "ClipboardApi", "git" to "GitApi", "secrets" to "SecretsApi", "notifications" to "NotificationsApi", "storage" to "StorageApi", "config" to "ConfigApi", "settings" to "SettingsApi", "log" to "LogApi",
    )

    // ------------------------------------------------------------------ the lists of names

    @Test
    fun thePermissionNamesAreThoseOfTheCatalog() {
        assertEquals(PermissionCatalog.ALL.map { it.name }.toSet(), union("PermissionName"))
    }

    @Test
    fun theErrorCodesAreThoseTheAppGives() {
        val codes = ApiError::class.java.declaredFields
            .filter { Modifier.isStatic(it.modifiers) && it.type == String::class.java }
            .map { it.get(null) as String }
            .toSet()
        assertTrue(codes.size >= 9)
        assertEquals(codes, union("ErrorCode"))
    }

    @Test
    fun theEditorEventsAreThoseTheAppSends() {
        assertEquals(EditorEvent.NAMES, members("EditorEventMap"))
        assertEquals(PluginManifestFile.EVENTS, members("EditorEventMap"))
    }

    @Test
    fun theHooksAreThoseTheAppCalls() {
        val keys = Hook.values().map { it.key }
        assertEquals(keys, members("HookEventMap"))
        assertEquals(keys, members("HookAnswers"))
    }

    @Test
    fun theIconsAreThoseOfTheApp() {
        assertEquals(UiParser.ICONS, union("IconName"))
    }

    @Test
    fun theTonesStylesAndButtonKindsAreThoseOfTheApp() {
        assertEquals(Tone.values().map { it.key }.toSet(), union("Tone"))
        assertEquals(TextStyle.values().map { it.key }.toSet(), union("TextStyle"))
        assertEquals(ButtonKind.values().map { it.key }.toSet(), union("ButtonKind"))
    }

    @Test
    fun thePiecesOfAScreenAreThoseTheParserReads() {
        val declared = Regex("^ {4}type: \"([a-z]+)\";", RegexOption.MULTILINE).findAll(dts).map { it.groupValues[1] }.toList()
        assertEquals(UiParser.TYPES.sorted(), declared.sorted())
        val inUnion = Regex("\\| (Ui[A-Za-z]+)").findAll(dts.substringAfter("type UiNode =").substringBefore(";")).count()
        assertEquals(UiParser.TYPES.size, inUnion)
    }

    @Test
    fun theColorNamesOfAThemeAreThoseOfTheApp() {
        assertEquals(com.whatcode.ui.ThemeColor.values().map { it.key }.toSet(), union("ThemeColorName"))
        assertEquals(com.whatcode.editor.SyntaxRole.values().map { it.key }.toSet(), union("SyntaxRoleName"))
    }

    @Test
    fun theApiVersionIsTheOneTheAppSpeaks() {
        assertTrue(dts.contains("readonly api: ${PluginManifestFile.API};"))
        assertTrue(prelude.contains("var API_VERSION = ${PluginManifestFile.API};"))
        assertTrue(dts.contains("(api version ${PluginManifestFile.API})"))
    }

    // ------------------------------------------------------------------ the shape of whatcode

    @Test
    fun whatcodeHasTheMembersTheDefinitionsDescribe() {
        assertEquals(literal("  var whatcode = {", 4).sorted(), members("Api").sorted())
        for ((space, type) in namespaces) {
            assertEquals("whatcode.$space", literal("    $space: {", 6).sorted(), members(type).sorted())
        }
    }

    @Test
    fun everyNamespaceOfTheDefinitionsIsOneOfWhatcode() {
        val declared = members("Api").filter { it != "api" && it != "plugin" }
        assertEquals(namespaces.keys.sorted(), declared.sorted())
    }

    @Test
    fun theConsoleAndTheGlobalFunctionsAreThoseOfThePlugin() {
        assertEquals(literal("  var console = {", 4).sorted(), members("ConsoleApi").sorted())
        val defined = Regex("define\\('([A-Za-z]+)'").findAll(prelude).map { it.groupValues[1] }.toSet()
        val functions = Regex("^declare function ([A-Za-z]+)\\(", RegexOption.MULTILINE).findAll(dts).map { it.groupValues[1] }.toSet()
        assertEquals(defined - "console", functions)
        assertTrue(dts.contains("declare const console: WhatCode.ConsoleApi;"))
        assertTrue(dts.contains("declare const whatcode: WhatCode.Api;"))
    }

    @Test
    fun theTextOfThePreludeIsReadTheWayItRunsWhereTheEngineLoads() {
        assumeTrue("The script engine does not load here.", NativeJsEngine.available)
        val engine = NativeJsEngine.create(PluginLimits.DEFAULT)!!
        try {
            assertEquals(JsStatus.OK, engine.prepare(prelude, 5_000).status)
            val shape = """
                var out = {};
                Object.keys(whatcode).forEach(function (k) {
                  var v = whatcode[k];
                  out[k] = v !== null && typeof v === 'object' && k !== 'plugin' ? Object.keys(v) : null;
                });
                out['__console'] = Object.keys(console);
                out['__globals'] = ['setTimeout', 'setInterval', 'clearTimeout', 'clearInterval', 'queueMicrotask'].filter(function (n) { return typeof globalThis[n] === 'function'; });
                console.log(JSON.stringify(out));
            """.trimIndent()
            assertEquals(JsStatus.OK, engine.run("shape.js", shape, false, 5_000).status)
            val turn = engine.turn("", 5_000)
            assertEquals(JsStatus.OK, turn.status)
            val logs = (Json.parse(turn.text) as Map<*, *>)["logs"] as List<*>
            val ran = Json.parse((logs.single() as Map<*, *>)["m"] as String) as Map<*, *>

            assertEquals(members("Api").sorted(), ran.keys.filter { !it.toString().startsWith("__") }.map { it.toString() }.sorted())
            for ((space, type) in namespaces) {
                assertEquals("whatcode.$space", members(type).sorted(), (ran[space] as List<*>).map { it.toString() }.sorted())
            }
            assertEquals(members("ConsoleApi").sorted(), (ran["__console"] as List<*>).map { it.toString() }.sorted())
            val functions = Regex("^declare function ([A-Za-z]+)\\(", RegexOption.MULTILINE).findAll(dts).map { it.groupValues[1] }.sorted().toList()
            assertEquals(functions, (ran["__globals"] as List<*>).map { it.toString() }.sorted())
        } finally {
            engine.close()
        }
    }

    @Test
    fun theDefinitionsAreBalancedAndSayWhatTheyAreFor() {
        assertEquals(dts.count { it == '{' }, dts.count { it == '}' })
        assertEquals(dts.count { it == '(' }, dts.count { it == ')' })
        assertTrue(dts.contains("PluginSdkTypesTest"))
        assertTrue(dts.contains("declare namespace WhatCode {"))
    }

    @Test
    fun theSettingsSectionsAreTheOnesOfABackup() {
        assertEquals(com.whatcode.settings.SettingsBackup.SECTIONS.map { it.file }.toSet(), union("SettingsSection"))
    }
}
