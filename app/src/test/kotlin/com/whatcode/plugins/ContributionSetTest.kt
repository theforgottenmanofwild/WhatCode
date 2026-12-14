package com.whatcode.plugins

import com.whatcode.ui.AccentColor
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which of what plugins declare is in force, and what waits for the person. */
class ContributionSetTest {

    private val CONTRIBUTES = """
        ,"contributes":{
          "themes":[{"id":"ocean","name":"Ocean","accent":"#176EB5","syntax":{"keyword":"#0451A5"}}],
          "snippets":[{"prefix":"tl","body":"// TODO"}],
          "tasks":[{"name":"Lint","command":"make lint"}],
          "servers":[{"id":"py","name":"My server","languages":["Python"],"command":["my-ls","--stdio"]}]
        }
    """.trimIndent()

    private fun perms(vararg p: Pair<String, String>) =
        p.joinToString(",", "[", "]") { """{"name":"${it.first}","mode":"${it.second}","reason":"r"}""" }

    private fun plugin(
        mode: String = "strict",
        enabled: Boolean = true,
        slackOff: Set<String> = emptySet(),
        firstUse: Set<String> = emptySet(),
        id: String = "com.example.todo-lens",
    ): InstalledPlugin {
        val m = PluginTestData.parsed(
            PluginTestData.manifest(
                id = id,
                permissions = perms("ui.theme" to mode, "config.snippets" to mode, "config.tasks" to mode, "config.lsp" to mode),
                extra = CONTRIBUTES,
            ),
        )
        return InstalledPlugin(m, PluginState("1.2.0", enabled, slackOff, firstUse), File("none"))
    }

    @Test
    fun aPluginThatAddsNothingAddsNothing() {
        val m = PluginTestData.parsed(PluginTestData.manifest())
        val set = ContributionSets.build(listOf(InstalledPlugin(m, PluginState("1.2.0"), File("none"))))
        assertTrue(set.themes.isEmpty() && set.snippets.isEmpty() && set.tasks.isEmpty() && set.servers.isEmpty() && set.pending.isEmpty())
    }

    @Test
    fun themesAndSnippetsAreInForceAtOnceButTasksAndServersWaitForApproval() {
        val set = ContributionSets.build(listOf(plugin()))
        assertEquals(1, set.themes.size)
        assertEquals("plugin:com.example.todo-lens:ocean", set.themes[0].accent.key)
        assertEquals(listOf("tl"), set.snippets.map { it.prefix })
        assertEquals(listOf("Lint (Todo Lens)"), set.tasks.map { it.task.name })
        assertFalse(set.tasks[0].approved)
        assertEquals(1, set.servers.size)
        assertFalse(set.servers[0].approved)
        assertTrue(set.approvedServers().isEmpty())
        assertEquals(listOf("Tasks", "Language servers"), set.pending.map { it.what })
    }

    @Test
    fun whatTheCodeOfAThemeGetsIsKept() {
        val entry = ContributionSets.build(listOf(plugin())).themes[0]
        assertEquals(1, entry.syntax.light.size)
        assertEquals(1, entry.syntax.dark.size)
        assertEquals(0xFF0451A5.toInt(), entry.syntax.forTheme(true).values.first())
    }

    @Test
    fun anApprovedTaskAndServerAreInForce() {
        val set = ContributionSets.build(listOf(plugin(firstUse = setOf("config.tasks", "config.lsp"))))
        assertTrue(set.tasks[0].approved)
        assertEquals(1, set.approvedServers().size)
        assertTrue(set.pending.isEmpty())
        assertEquals("plugin-com_example_todo-lens-py", set.approvedServers()[0].key)
        assertTrue(set.approvedServers()[0].def().external)
    }

    @Test
    fun aServerWaitingForApprovalIsFoundByLanguage() {
        val set = ContributionSets.build(listOf(plugin()))
        assertEquals(1, set.pendingServersFor("Python").size)
        assertTrue(set.pendingServersFor("Go").isEmpty())
    }

    @Test
    fun aPluginThatIsOffAddsNothing() {
        val set = ContributionSets.build(listOf(plugin(enabled = false)))
        assertTrue(set.themes.isEmpty() && set.snippets.isEmpty() && set.tasks.isEmpty() && set.servers.isEmpty() && set.pending.isEmpty())
    }

    @Test
    fun aSlackPermissionSwitchedOffTakesItsKindAway() {
        val set = ContributionSets.build(listOf(plugin(mode = "slack", slackOff = setOf("ui.theme", "config.tasks"))))
        assertTrue(set.themes.isEmpty())
        assertTrue(set.tasks.isEmpty())
        assertEquals(listOf("tl"), set.snippets.map { it.prefix })
        assertEquals(1, set.servers.size)
    }

    @Test
    fun aThemeWithoutAnAccentTakesTheBlueOne() {
        val m = PluginTestData.parsed(
            PluginTestData.manifest(
                permissions = perms("ui.theme" to "strict"),
                extra = ""","contributes":{"themes":[{"id":"t","name":"Code only","syntax":{"string":"#A31515"}}]}""",
            ),
        )
        val set = ContributionSets.build(listOf(InstalledPlugin(m, PluginState("1.2.0"), File("none"))))
        val accent = set.themes[0].accent
        assertTrue(accent.light != 0 && accent.dark != 0)
        assertEquals(AccentColor.BLUE.light, accent.light)
    }

    @Test
    fun twoPluginsWithTheSameTaskNameStayApart() {
        val set = ContributionSets.build(listOf(plugin(id = "com.example.aaa"), plugin(id = "com.example.bbb")))
        // Both are called "Todo Lens", so the second task name is the same as the first and is left out.
        assertEquals(1, set.tasks.size)
        assertEquals(2, set.servers.size)
    }

    @Test
    fun theFingerprintChangesWhenApprovalDoes() {
        val before = ContributionSets.build(listOf(plugin())).fingerprint()
        val after = ContributionSets.build(listOf(plugin(firstUse = setOf("config.tasks")))).fingerprint()
        assertNotEquals(before, after)
        assertEquals(before, ContributionSets.build(listOf(plugin())).fingerprint())
        assertNull(ContributionSet.EMPTY.themeByKey("x"))
    }
}
