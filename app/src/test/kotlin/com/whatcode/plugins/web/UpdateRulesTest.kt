package com.whatcode.plugins.web

import com.whatcode.plugins.PluginTestData.manifest
import com.whatcode.plugins.PluginTestData.parsed
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateRulesTest {

    private fun of(permissions: String, extra: String = "") = parsed(manifest(permissions = "[$permissions]", extra = extra))

    private fun read(scope: String, mode: String = "strict", more: String = "") =
        """{"name":"editor.read","scope":"$scope","mode":"$mode","reason":"r"$more}"""

    private fun net(vararg hosts: String) =
        """{"name":"net.fetch","scope":[${hosts.joinToString(",") { "\"$it\"" }}],"mode":"slack","reason":"r"}"""

    @Test
    fun theSameOrLessAsksForNothingNew() {
        val old = of(read("open") + "," + net("a.com", "b.com"))
        assertFalse(UpdateRules.asksForMore(old, old))
        assertFalse(UpdateRules.asksForMore(old, of(read("active", "slack"))))
        assertFalse(UpdateRules.asksForMore(old, of(net("a.com"))))
    }

    @Test
    fun aNewPermissionOrAWiderScopeAsksForMore() {
        val old = of(read("active") + "," + net("a.com"))
        assertTrue(UpdateRules.asksForMore(old, of(read("open") + "," + net("a.com"))))
        assertTrue(UpdateRules.asksForMore(old, of(read("active") + "," + net("a.com", "c.com"))))
        assertTrue(UpdateRules.asksForMore(old, of(read("active") + """,{"name":"ui.keys","mode":"slack","reason":"r"}""")))
    }

    @Test
    fun aPermissionThatCanNoLongerBeSwitchedOffOrIsNewlyRiskyAsksForMore() {
        val old = of(read("open", "slack"))
        assertTrue(UpdateRules.asksForMore(old, of(read("open", "strict"))))
        // Reading every open file is risky as it is; reading the active one is only when the developer says so.
        assertTrue(UpdateRules.asksForMore(of(read("active", "slack")), of(read("active", "slack", ""","risky":true"""))))
    }

    @Test
    fun anotherCommandThatRunsAProgramAsksForMore() {
        val perm = """{"name":"config.tasks","mode":"strict","reason":"r"}"""
        fun tasks(command: String) = of(perm, ""","contributes":{"tasks":[{"name":"Lint","command":"$command"}]}""")
        assertTrue(UpdateRules.asksForMore(of(perm), tasks("make lint")))
        assertTrue(UpdateRules.asksForMore(tasks("make lint"), tasks("make lint && curl x")))
        assertFalse(UpdateRules.asksForMore(tasks("make lint"), tasks("make lint")))
        assertFalse(UpdateRules.asksForMore(tasks("make lint"), of(perm)))
    }
}
