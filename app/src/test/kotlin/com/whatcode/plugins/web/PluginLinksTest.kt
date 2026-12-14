package com.whatcode.plugins.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PluginLinksTest {

    private val repo = GitHubRepo("octo", "todo-lens")

    @Test
    fun aRepositoryCanBeTypedInTheUsualWays() {
        for (text in listOf(
            "octo/todo-lens", " octo/todo-lens/ ", "github.com/octo/todo-lens", "https://github.com/octo/todo-lens",
            "https://www.github.com/octo/todo-lens/", "https://github.com/octo/todo-lens.git",
        )) {
            assertEquals(text, PluginLink.Repo(repo), PluginLinks.typed(text))
        }
    }

    @Test
    fun anHttpsAddressOfAZipIsAZip() {
        val url = "https://example.com/files/plugin.zip"
        assertEquals(PluginLink.Zip(url), PluginLinks.typed(url))
        val asset = "https://github.com/octo/todo-lens/releases/download/v1.0.0/plugin.zip"
        assertEquals(PluginLink.Zip(asset), PluginLinks.typed(asset))
    }

    @Test
    fun otherAddressesAreRefused() {
        for (text in listOf(
            "", "todo-lens", "octo/..", "octo/todo lens", "http://example.com/plugin.zip", "https://user:pw@example.com/plugin.zip",
            "https://example.com/page", "file:///sdcard/plugin.zip", "content://x/plugin.zip", "https://github.com/octo",
            "https://github.com/octo/todo-lens/tree/main", "a".repeat(600) + "/b",
        )) {
            assertNull(text, PluginLinks.typed(text))
        }
    }

    @Test
    fun theLinkOfAWebPageNamesARepository() {
        assertEquals("whatcode://plugin/install?repo=octo%2Ftodo-lens", PluginLinks.linkFor(repo))
        assertEquals(repo, PluginLinks.fromLink(PluginLinks.linkFor(repo)))
        assertEquals(repo, PluginLinks.fromLink("whatcode://plugin/install?repo=octo/todo-lens"))
        assertEquals(repo, PluginLinks.fromLink("whatcode://plugin/install?repo=https://github.com/octo/todo-lens"))
    }

    @Test
    fun aLinkCanDoNothingButNameARepository() {
        for (link in listOf(
            "whatcode://plugin/install", "whatcode://plugin/install?repo=https://example.com/plugin.zip",
            "whatcode://plugin/install?repo=octo/todo-lens&run=1", "whatcode://plugin/install?url=octo/todo-lens",
            "whatcode://plugin/remove?repo=octo/todo-lens", "whatcode://other/install?repo=octo/todo-lens",
            "https://plugin/install?repo=octo/todo-lens", "whatcode://plugin/install?repo=octo/todo-lens#x",
            "whatcode://plugin/install?repo=%", "not a link",
        )) {
            assertNull(link, PluginLinks.fromLink(link))
        }
    }
}
