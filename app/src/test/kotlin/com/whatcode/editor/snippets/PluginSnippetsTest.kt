package com.whatcode.editor.snippets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The snippets that plugins bring sit between the person's own and the built-in ones. */
class PluginSnippetsTest {

    private fun snip(prefix: String, body: String, lang: String? = null) = Snippet(prefix, prefix, body, lang)

    @Test
    fun thePersonsFirstThenPluginsThenBuiltIn() {
        val source = SnippetSource(
            builtIn = true,
            user = listOf(snip("mine", "u")),
            plugin = listOf(snip("theirs", "p")),
        )
        val list = Snippets.available("Python", source)
        val prefixes = list.map { it.prefix }
        assertEquals("mine", prefixes[0])
        assertEquals("theirs", prefixes[1])
        assertTrue("main" in prefixes)
    }

    @Test
    fun aSnippetOfThePersonReplacesOneOfAPluginWithTheSamePrefix() {
        val source = SnippetSource(builtIn = false, user = listOf(snip("x", "mine")), plugin = listOf(snip("x", "theirs"), snip("y", "theirs")))
        assertEquals(listOf("mine", "theirs"), Snippets.available("Python", source).map { it.body })
        assertEquals("mine", Snippets.find("Python", "x", source)!!.body)
    }

    @Test
    fun aSnippetOfAPluginReplacesABuiltInOneWithTheSamePrefix() {
        val builtIn = BuiltInSnippets.forLanguage("Python").first { it.prefix == "main" }
        val source = SnippetSource(builtIn = true, plugin = listOf(snip("main", "plugin main")))
        val mains = Snippets.available("Python", source).filter { it.prefix == "main" }
        assertEquals(listOf("plugin main"), mains.map { it.body })
        assertTrue(builtIn.body != "plugin main")
    }

    @Test
    fun twoPluginsWithTheSamePrefixGiveTheFirstOne() {
        val source = SnippetSource(builtIn = false, plugin = listOf(snip("x", "first"), snip("x", "second")))
        assertEquals(listOf("first"), Snippets.available("Python", source).map { it.body })
    }

    @Test
    fun aSnippetForOneLanguageIsOnlyForThatLanguage() {
        val source = SnippetSource(builtIn = false, plugin = listOf(snip("py", "a", "Python"), snip("all", "b"), snip("kt", "c", "Kotlin")))
        assertEquals(listOf("py", "all"), Snippets.available("Python", source).map { it.prefix })
        assertEquals(listOf("all", "kt"), Snippets.available("Kotlin", source).map { it.prefix })
    }

    @Test
    fun withoutPluginsNothingChanges() {
        val a = Snippets.available("Python", SnippetSource())
        val b = Snippets.available("Python", SnippetSource(plugin = emptyList()))
        assertEquals(a.map { it.prefix }, b.map { it.prefix })
        assertTrue(a.isNotEmpty())
    }
}
