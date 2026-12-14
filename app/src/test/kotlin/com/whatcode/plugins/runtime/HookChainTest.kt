package com.whatcode.plugins.runtime

import com.whatcode.plugins.InstalledPlugin
import com.whatcode.plugins.PluginState
import com.whatcode.plugins.PluginTestData
import com.whatcode.plugins.api.FakeSurface
import com.whatcode.plugins.api.TextSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** The order, the deadlines and what each plugin may see and change, with no engine. */
class HookChainTest {

    private val clock = TestClock()
    private val logs = PluginLogs()
    private val chain = HookChain(clock, logs)
    private val surface = FakeSurface().apply { add(1, "a.py", "hello") }
    private val seen = mutableListOf<Pair<String, Map<String, Any?>>>()
    private var outcome: HookOutcome? = null

    private fun plugin(id: String, vararg names: String, installedAt: Long = 0): InstalledPlugin {
        val permissions = names.joinToString(",", "[", "]") { """{"name":"$it","mode":"strict","reason":"r"}""" }
        val manifest = PluginTestData.parsed(PluginTestData.manifest(id = id, permissions = permissions))
        return InstalledPlugin(manifest, PluginState("1.2.0", firstUse = names.toSet(), installedAt = installedAt), File("unused"))
    }

    /** A participant that answers at once with what [answer] makes of the event; a null [answer] never answers. */
    private fun who(id: String, vararg names: String, answer: ((Map<String, Any?>) -> Any?)?) =
        HookParticipant(plugin(id, *names)) { _, event, reply ->
            seen.add(id to event)
            if (answer != null) reply(HookReply(answer(event)))
        }

    private fun run(subject: HookSubject, vararg participants: HookParticipant) {
        chain.run(participants.toList(), subject, surface) { outcome = it }
        clock.pump()
    }

    private fun save() = HookSubject.Save(1, "manual")

    private fun change(text: String) = mapOf("edits" to listOf(mapOf("start" to 0L, "end" to 0L, "text" to text)))

    @Test
    fun eachSeesTheChangesOfThoseBeforeItAndACancelEndsIt() {
        run(
            save(),
            who("a.first", "editor.intercept", "editor.edit") { change("1") },
            who("a.second", "editor.intercept", "editor.read") { mapOf("cancel" to true, "reason" to "not yet") },
            who("a.third", "editor.intercept") { null },
        )
        assertEquals("1hello", surface.texts[1])
        assertEquals("1hello", seen[1].second["text"])
        assertEquals(listOf("a.first", "a.second"), seen.map { it.first })
        assertEquals("not yet", outcome!!.reason)
    }

    @Test
    fun oneThatDoesNotAnswerIsPassedOverAndItsLateAnswerIsIgnored() {
        var late: ((HookReply?) -> Unit)? = null
        val slow = HookParticipant(plugin("a.slow", "editor.intercept")) { _, _, reply -> late = reply }
        run(save(), slow, who("a.next", "editor.intercept") { null })
        assertNull(outcome)
        clock.expire()
        clock.pump()
        assertNull(outcome!!.cancelledBy)
        outcome = null
        late!!(HookReply(mapOf("cancel" to true)))
        clock.pump()
        assertNull(outcome)
        assertEquals(1, logs.count("a.slow", LogKind.HOOK))
    }

    @Test
    fun theTextIsSeenAndChangedOnlyWithThePermissionsForThat() {
        run(save(), who("a.blind", "editor.intercept") { change("x") })
        assertFalse(seen[0].second.containsKey("text"))
        assertEquals("hello", surface.texts[1])
        assertEquals(1, logs.count("a.blind", LogKind.DENIED))
    }

    @Test
    fun aChangeMadeForTextThatHasSinceChangedIsLeftOut() {
        var reply: ((HookReply?) -> Unit)? = null
        val slow = HookParticipant(plugin("a.slow", "editor.intercept", "editor.edit")) { _, _, r -> reply = r }
        run(save(), slow)
        surface.edit(1, listOf(TextSpan(0, 0, "typed ")), 0, 0, "")
        reply!!(HookReply(change("x")))
        clock.pump()
        assertEquals("typed hello", surface.texts[1])
    }

    @Test
    fun anEditIsRewrittenButACutOnlyStopped() {
        val paste = HookSubject.Edit(1, "paste", listOf(TextSpan(0, 0, "abc")))
        run(paste, who("a.p", "editor.intercept", "editor.edit") { change("ABC") })
        assertEquals(listOf("ABC"), outcome!!.spans!!.map { it.text })
        val cut = HookSubject.Edit(1, "cut", listOf(TextSpan(0, 5, "")))
        run(cut, who("a.c", "editor.intercept", "editor.edit") { change("ABC") })
        assertNull(outcome!!.spans)
        assertEquals("hello", surface.texts[1])
    }

    @Test
    fun aCommandCanBeReplacedByAnother() {
        run(HookSubject.Run("menu.new", "New"), who("a.o", "app.override") { mapOf("command" to "menu.open") })
        assertEquals("menu.open", outcome!!.command)
    }

    @Test
    fun theOneInstalledFirstIsAskedFirst() {
        val list = listOf(plugin("a.late", "editor.intercept", installedAt = 2), plugin("a.early", "editor.intercept", installedAt = 1))
        assertEquals(listOf("a.early", "a.late"), HookOrder.of(list, Hook.SAVE).map { it.manifest.id })
        assertEquals(emptyList<Any>(), HookOrder.of(list, Hook.COMMAND))
    }
}
