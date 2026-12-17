package com.whatcode.plugins.runtime

import com.whatcode.plugins.InstalledPlugin
import com.whatcode.plugins.PluginState
import com.whatcode.plugins.PluginTestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class ProviderChainTest {

    private val clock = TestClock()

    private fun plugin(id: String, ask: (((HookReply?) -> Unit) -> Unit)) = HookParticipant(
        InstalledPlugin(PluginTestData.parsed(PluginTestData.manifest(id = id)), PluginState("1.2.0"), File(".")),
    ) { _, _, reply -> ask(reply) }

    @Test
    fun everyAnswerInTimeIsUsedAndALateOneIsNot() {
        var late: ((HookReply?) -> Unit)? = null
        var got: List<ProviderAnswer>? = null
        ProviderChain(clock, PluginLogs()).ask(
            listOf(
                plugin("com.example.a") { it(HookReply("first")) },
                plugin("com.example.b") { late = it },
                plugin("com.example.c") { it(HookReply(null, failed = true)) },
            ),
            Hook.COMPLETE, { emptyMap() },
        ) { got = it }
        clock.pump()
        assertNull(got)
        clock.expire()
        assertEquals(listOf<Any?>("first"), got!!.map { it.answer })
        late!!.invoke(HookReply("late"))
        clock.pump()
        assertEquals(1, got!!.size)
    }

    @Test
    fun suggestionsAreReadAndThoseThatDoNotFitTheWordAreLeftOut() {
        val answer = mapOf(
            "items" to listOf(
                mapOf("label" to "reprint"), mapOf("label" to "print", "insert" to "print()", "kind" to "function"),
                mapOf("label" to "other"), mapOf("label" to "two\nlines"), "nonsense",
            ),
        )
        val found = Providers.matching(listOf(ProviderAnswer("p", "P", answer)), "pri")
        assertEquals(listOf("print", "reprint"), found.map { it.second.label })
        assertEquals("print()", found[0].second.insert)
        assertEquals(3, Providers.kindNumber(found[0].second.kind))
        assertNull(Providers.completions("text"))
        assertNull(Providers.hover(mapOf("text" to "  ")))
        assertEquals("Name", Providers.hover(mapOf("text" to "t", "title" to "Name"))!!.title)
    }
}
