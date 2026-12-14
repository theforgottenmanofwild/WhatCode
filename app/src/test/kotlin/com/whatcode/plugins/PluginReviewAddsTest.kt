package com.whatcode.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the review screen says a plugin adds, with the commands word for word. */
class PluginReviewAddsTest {

    private fun review(contributes: String, vararg permissions: String): PluginReview {
        val list = permissions.joinToString(",", "[", "]") { """{"name":"$it","mode":"strict","reason":"r"}""" }
        val m = PluginTestData.parsed(PluginTestData.manifest(permissions = list, extra = ""","contributes":$contributes"""))
        return PluginReview.of(m)
    }

    @Test
    fun aPluginThatAddsNothingHasNoLines() {
        val r = PluginReview.of(PluginTestData.parsed(PluginTestData.manifest(permissions = "[]")))
        assertTrue(r.adds.isEmpty())
        assertFalse(r.hasStrong)
    }

    @Test
    fun tasksAndServersShowTheirCommandsAndCountAsStrong() {
        val r = review(
            """{"tasks":[{"name":"Lint","command":"make lint","cwd":"sub"}],
               "servers":[{"id":"s","name":"My server","languages":["Python","Go"],"command":["my-ls","--stdio"]}]}""",
            "config.tasks", "config.lsp",
        )
        assertEquals(2, r.adds.size)
        assertTrue(r.adds.all { it.strong })
        assertEquals(listOf("Lint: make lint (in sub)"), r.adds[0].details)
        assertEquals(listOf("My server (Go, Python): my-ls --stdio"), r.adds[1].details)
        assertTrue(r.hasStrong)
    }

    @Test
    fun themesAndSnippetsAreLightLines() {
        val r = review(
            """{"themes":[{"id":"a","name":"Ocean","accent":"#176EB5","syntax":{"keyword":"#0451A5"}},{"id":"b","name":"Plain","accent":"#176EB5"}],
               "snippets":[{"prefix":"tl","body":"x"},{"prefix":"td","body":"y"}]}""",
            "ui.theme", "config.snippets",
        )
        assertEquals(listOf("Themes", "Snippets"), r.adds.map { it.title })
        assertTrue(r.adds.none { it.strong })
        assertEquals(listOf("Ocean: an accent colour and colours of code", "Plain: an accent colour"), r.adds[0].details)
        assertEquals(listOf("2 snippets: tl, td"), r.adds[1].details)
        // The permissions of these two are not strong, so the review has no strong warning.
        assertFalse(r.hasStrong)
    }
}
