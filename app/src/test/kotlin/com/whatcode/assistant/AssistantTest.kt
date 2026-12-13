package com.whatcode.assistant

import com.whatcode.hosting.HostHttp
import com.whatcode.hosting.HostRequest
import com.whatcode.hosting.HostResponse
import com.whatcode.lsp.Diagnostic
import com.whatcode.lsp.Json
import com.whatcode.lsp.Problems
import com.whatcode.remote.SecretLock
import com.whatcode.settings.SettingsBackup
import com.whatcode.settings.ValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class AssistantTest {

    private class Values : ValueStore {
        val map = HashMap<String, Any?>()
        override fun get(key: String): Any? = map[key]
        override fun put(key: String, value: Any?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    private object Backwards : SecretLock {
        override fun lock(plain: ByteArray) = String(plain, Charsets.UTF_8).reversed()
        override fun open(locked: String) = locked.reversed().toByteArray(Charsets.UTF_8)
    }

    private fun settings(values: Values = Values(), secrets: Values = Values()) = AssistantSettings(values, secrets, Backwards)

    private fun ready(): AssistantSettings = settings().apply {
        enabled = true
        address = "https://api.example.org/v1/"
        model = "some-model"
        setKey(" secret-key ")
    }

    private class Fake(val status: Int = 200, val body: String = ok("Hello")) : HostHttp {
        val asked = ArrayList<HostRequest>()
        override fun send(request: HostRequest): HostResponse {
            asked.add(request)
            return HostResponse(status, body)
        }
    }

    private companion object {
        fun ok(text: String) = """{"choices":[{"message":{"role":"assistant","content":${Json.write(text)}},"finish_reason":"stop"}]}"""
    }

    // ------------------------------------------------------------------ settings

    @Test
    fun addressesAreHttpsOnlyAndPlain() {
        assertEquals("https://api.example.org/v1", Endpoint.parse(" https://API.example.org/v1/ ")?.text)
        assertEquals("api.example.org:8443", Endpoint.parse("https://api.example.org:8443")?.host)
        assertEquals("https://h.org/v1/chat/completions", Endpoint.parse("https://h.org/v1")?.chatUrl)
        for (bad in listOf(
            "http://h.org", "h.org", "https://", "https://user@h.org", "https://h.org/a b", "https://h.org/v1?x=1",
            "https://h.org/../x", "https://h .org", "ftp://h.org", "https://h.org/#a", "https://-h.org",
        )) assertNull(bad, Endpoint.parse(bad))
    }

    @Test
    fun theAssistantIsOffAndNothingIsSetByDefault() {
        val s = settings()
        assertFalse(s.enabled)
        assertEquals("", s.address)
        assertEquals("", s.model)
        assertEquals(AssistantSettings.DEFAULT_CHARS, s.maxChars)
        assertNull(s.key())
        assertNotNull(s.missing())
    }

    @Test
    fun whatIsMissingIsSaidInOrder() {
        val s = settings()
        assertTrue(s.missing()!!.contains("off"))
        s.enabled = true
        assertTrue(s.missing()!!.contains("address"))
        s.address = "https://h.org/v1"
        assertTrue(s.missing()!!.contains("model"))
        s.model = "m"
        assertTrue(s.missing()!!.contains("key"))
        assertTrue(s.setKey("k"))
        assertNull(s.missing())
    }

    @Test
    fun aKeyNeedsAnAddressAndOnlyWorksForIt() {
        val s = settings()
        assertFalse(s.setKey("k"))
        s.address = "https://one.org/v1"
        assertTrue(s.setKey(" abc "))
        assertEquals("abc", s.key())
        s.address = "https://one.org/other/path"
        assertEquals("abc", s.key())
        s.address = "https://two.org/v1"
        assertNull(s.key())
        s.address = "https://one.org/v1"
        assertEquals("abc", s.key())
        s.setKey("")
        assertNull(s.key())
    }

    @Test
    fun badSavedValuesAreIgnored() {
        val v = Values()
        v.map[AssistantSettings.ENDPOINT] = "http://insecure.org"
        v.map[AssistantSettings.MODEL] = "two words"
        v.map[AssistantSettings.MAX_CHARS] = 5
        val s = settings(v)
        assertEquals("", s.address)
        assertEquals("", s.model)
        assertEquals(AssistantSettings.DEFAULT_CHARS, s.maxChars)
        s.maxChars = 10_000_000
        assertEquals(AssistantSettings.CHARS_RANGE.last, s.maxChars)
    }

    @Test
    fun aBackupHoldsTheChoicesAndNeverTheKey() {
        val section = SettingsBackup.section(AssistantSettings.FILE)!!
        assertNotNull(section.kindOf(AssistantSettings.ENABLED))
        assertNotNull(section.kindOf(AssistantSettings.MAX_CHARS))
        assertNull(section.kindOf(AssistantSettings.KEY))
        assertNull(section.kindOf("key"))
        val endpoint = section.kindOf(AssistantSettings.ENDPOINT)!!
        assertEquals("https://h.org/v1", endpoint.fromFile("https://h.org/v1"))
        assertNull(endpoint.fromFile("http://h.org"))
        assertNull(section.kindOf(AssistantSettings.MAX_CHARS)!!.fromFile(5L))
    }

    // ------------------------------------------------------------------ requests and answers

    @Test
    fun aRequestHoldsOnlyTheModelAndTheMessages() {
        val body = Json.parse(Chat.body("m", listOf(ChatMessage("system", "s"), ChatMessage("user", "u\n\"q\"")))) as Map<*, *>
        assertEquals(setOf("model", "messages", "stream"), body.keys)
        assertEquals("m", body["model"])
        val messages = body["messages"] as List<*>
        assertEquals("u\n\"q\"", (messages[1] as Map<*, *>)["content"])
    }

    @Test
    fun answersAreRead() {
        assertEquals("Hi", Chat.parse(HostResponse(200, ok("  Hi \n"))).text)
        val parts = """{"choices":[{"message":{"content":[{"type":"text","text":"A"},{"type":"text","text":"B"}]},"finish_reason":"length"}]}"""
        val a = Chat.parse(HostResponse(200, parts))
        assertEquals("AB", a.text)
        assertTrue(a.cut)
    }

    @Test
    fun badAnswersBecomeWords() {
        fun words(status: Int, body: String) = try {
            Chat.parse(HostResponse(status, body))
            fail("no error")
            ""
        } catch (e: IOException) {
            e.message!!
        }
        assertTrue(words(401, """{"error":{"message":"bad key"}}""").let { it.contains("refused the key") && it.contains("bad key") })
        assertTrue(words(404, "").contains("model"))
        assertTrue(words(429, "not json").contains("Too many"))
        assertTrue(words(503, "{}").contains("503"))
        assertTrue(words(200, "not json").contains("could not be read"))
        assertTrue(words(200, """{"choices":[]}""").contains("could not be read"))
        assertTrue(words(200, ok("   ")).contains("empty"))
    }

    // ------------------------------------------------------------------ the client

    @Test
    fun nothingIsSentWhileOffOrNotSetUp() {
        val http = Fake()
        val off = settings().apply { address = "https://h.org/v1"; model = "m"; setKey("k") }
        try {
            AssistantClient(off, http).ask(Prompts.explain("a.kt", "x", 100))
            fail("sent while off")
        } catch (_: IOException) {
        }
        val noKey = settings().apply { enabled = true; address = "https://h.org/v1"; model = "m" }
        try {
            AssistantClient(noKey, http).ask(Prompts.explain("a.kt", "x", 100))
            fail("sent without a key")
        } catch (_: IOException) {
        }
        assertTrue(http.asked.isEmpty())
    }

    @Test
    fun theKeyGoesOnlyInTheHeaderToTheSavedAddress() {
        val http = Fake()
        val s = ready()
        val prepared = Prompts.explain("a.kt", "val x = 1", 1000)
        assertEquals("Hello", AssistantClient(s, http).ask(prepared).text)
        val sent = http.asked.single()
        assertEquals("POST", sent.method)
        assertEquals("https://api.example.org/v1/chat/completions", sent.url)
        assertEquals("Bearer secret-key", sent.headers["Authorization"])
        assertFalse(sent.body!!.contains("secret-key"))
        assertFalse(prepared.preview(s.endpoint!!, s.model).contains("secret-key"))
    }

    @Test
    fun theTextShownIsTheTextSent() {
        val http = Fake()
        val s = ready()
        val prepared = Prompts.fix("a.kt", Problems.Listed("file:///a.kt", 2, 4, Diagnostic.ERROR, "oops \"x\"", "kt(1)"), "a\nb\nc\nd", 1000)
        AssistantClient(s, http).ask(prepared)
        val body = Json.parse(http.asked.single().body!!) as Map<*, *>
        val preview = prepared.preview(s.endpoint!!, s.model)
        for (m in body["messages"] as List<*>) assertTrue(preview.contains((m as Map<*, *>)["content"] as String))
        assertTrue(preview.contains("https://api.example.org/v1/chat/completions"))
        assertTrue(preview.contains("some-model"))
    }

    // ------------------------------------------------------------------ clipping

    @Test
    fun textIsCutAtTheEndOfALine() {
        assertEquals(0, Clip.head("short", 10).dropped)
        val c = Clip.head("one\ntwo\nthree\nfour", 14)
        assertEquals("one\ntwo\nthree", c.text)
        assertEquals(5, c.dropped)
        // "one\ntwo\nthree" is 13 characters, more than 12, so the cut goes back to the end of the line before it.
        val tight = Clip.head("one\ntwo\nthree\nfour", 12)
        assertEquals("one\ntwo", tight.text)
        assertEquals(11, tight.dropped)
        assertEquals("abcdefghij", Clip.head("abcdefghijklmnop", 10).text)
        assertEquals("ab", Clip.head("ab\uD83D\uDE00cd", 3).text)
    }

    private fun section(name: String, size: Int) = "diff --git a/$name b/$name\n--- a/$name\n+++ b/$name\n" + "+x\n".repeat(size) + ""

    @Test
    fun aBigFileDoesNotTakeTheRoomOfTheOthers() {
        val diff = section("lock.json", 500) + section("a.kt", 3) + section("b.kt", 4)
        val clip = Clip.diff(diff, 400)
        assertEquals(listOf("lock.json"), clip.left)
        assertTrue(clip.text.startsWith("diff --git a/a.kt"))
        assertTrue(clip.text.contains("b/b.kt"))
        assertFalse(clip.text.contains("lock.json"))
        assertTrue(clip.text.length <= 400)
        assertEquals(0, Clip.diff(diff, 100_000).left.size)
    }

    @Test
    fun whenNoFileFitsTheFirstIsCut() {
        val clip = Clip.diff(section("big.kt", 300) + section("other.kt", 300), 200)
        assertEquals(listOf("other.kt"), clip.left)
        assertTrue(clip.dropped > 0)
        assertTrue(clip.text.length <= 200)
    }

    // ------------------------------------------------------------------ prompts

    @Test
    fun theFenceIsLongerThanAnyBackticksInTheText() {
        val p = Prompts.explain("a.md", "use ```code``` here", 1000)
        val user = p.messages.last().content
        assertTrue(user.contains("````\nuse ```code``` here\n````"))
        assertEquals("system", p.messages.first().role)
    }

    @Test
    fun aLongSelectionIsCutAndSaid() {
        val p = Prompts.explain("a.kt", "line\n".repeat(100), 50)
        assertTrue(p.notes.single().contains("not sent"))
        assertTrue(p.messages.last().content.length < 200)
    }

    @Test
    fun aProblemSendsOnlyTheLinesAroundIt() {
        val file = (1..200).joinToString("\n") { "line $it" }
        val problem = Problems.Listed("file:///a.kt", 100, 3, Diagnostic.ERROR, "Unresolved reference", "kotlin")
        val p = Prompts.fix("a.kt", problem, file, 100_000)
        val user = p.messages.last().content
        assertTrue(user.contains(">> 101: line 101"))
        assertTrue(user.contains("   76: line 76"))
        assertFalse(user.contains("line 75\n"))
        assertTrue(user.contains("line 126"))
        assertFalse(user.contains("line 127"))
        assertTrue(user.contains("Error, kotlin: Unresolved reference"))
        assertTrue(user.contains("At line 101, column 4"))
    }

    @Test
    fun aProblemNearTheStartOrPastTheEndStillWorks() {
        val problem = Problems.Listed("u", 0, 0, Diagnostic.WARNING, "w", "")
        assertTrue(Prompts.fix("a", problem, "only\n", 1000).messages.last().content.contains(">> 1: only"))
        val far = Problems.Listed("u", 500, 0, Diagnostic.WARNING, "w", "")
        assertNotNull(Prompts.fix("a", far, "a\nb", 1000))
    }

    @Test
    fun aCommitMessageNeedsStagedChanges() {
        assertNull(Prompts.commit("  \n", 1000))
        val p = Prompts.commit(section("a.kt", 2), 10_000)!!
        assertTrue(p.messages.last().content.contains("diff --git a/a.kt"))
        assertTrue(p.notes.isEmpty())
        val cut = Prompts.commit(section("a.kt", 2) + section("b.kt", 400), 200)!!
        assertTrue(cut.notes.single().contains("b.kt"))
    }

    @Test
    fun aMessageFromTheServiceIsMadeReady() {
        assertEquals("Add a thing", CommitText.clean("```\nAdd a thing\n```"))
        assertEquals("Add a thing", CommitText.clean("\"Add a thing\""))
        assertEquals("Add a thing", CommitText.clean("Commit message: Add a thing"))
        assertEquals("Add a thing\n\nBecause.", CommitText.clean("Add a thing\n\nBecause.\n\nCo-authored-by: X <x@y.z>\nSigned-off-by: Z"))
    }
}
