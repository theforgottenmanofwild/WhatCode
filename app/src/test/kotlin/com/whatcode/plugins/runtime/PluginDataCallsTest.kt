package com.whatcode.plugins.runtime

import com.whatcode.plugins.DeclaredPermission
import com.whatcode.plugins.PluginManifest
import com.whatcode.plugins.PluginManifestFile
import com.whatcode.plugins.PluginReview
import com.whatcode.plugins.PluginStore
import com.whatcode.plugins.PluginTestData
import com.whatcode.plugins.READ_AND_SEND
import com.whatcode.plugins.api.ActiveFile
import com.whatcode.plugins.api.ApiResult
import com.whatcode.plugins.api.ClipboardSurface
import com.whatcode.plugins.api.GitCalls
import com.whatcode.plugins.api.GitRun
import com.whatcode.plugins.api.GitSurface
import com.whatcode.plugins.api.NotificationLimiter
import com.whatcode.plugins.api.NotifySurface
import com.whatcode.plugins.api.PluginApp
import com.whatcode.plugins.api.PluginDialog
import com.whatcode.plugins.api.TermRun
import com.whatcode.plugins.api.TerminalSurface
import com.whatcode.remote.SecretLock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Clipboard, git, secrets and notifications, from a script with the real engine and by themselves. */
class PluginDataCallsTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val id = "com.example.todo-lens"
    private val logs = PluginLogs()
    private val clock = TestClock()
    private var runner: PluginRunner? = null
    private var project: File? = null
    private var copied: String? = "secret"
    private val ran = ArrayList<List<String>>()
    private val questions = ArrayList<String>()
    private val asked = ArrayList<String>()
    private val posted = ArrayList<String>()
    private var allowPush = false
    private val commands = ArrayList<List<String>>()
    private var storeRoot: File? = null

    private val clipboardSurface = object : ClipboardSurface {
        override val canRead = true
        override fun read() = copied
        override fun write(text: String): Boolean {
            copied = text
            return true
        }
    }

    private val app = object : PluginApp {
        override fun activeFile(reply: (ActiveFile?) -> Unit) = reply(null)
        override fun projectFolder(reply: (String?) -> Unit) = reply(project?.path)
        override fun askFirstUse(plugin: PluginManifest, permission: DeclaredPermission, reply: (Boolean?) -> Unit) = reply(true)
        override fun clipboard(work: (ClipboardSurface?) -> Unit) = work(clipboardSurface)
        override fun git() = object : GitSurface {
            override fun run(cwd: String, args: List<String>, stdin: String, done: (GitRun) -> Unit) {
                ran.add(args)
                done(GitRun(0, "", ""))
            }
        }
        override fun secretLock() = object : SecretLock {
            override fun lock(plain: ByteArray) = "locked:" + String(plain).reversed()
            override fun open(locked: String) = locked.removePrefix("locked:").reversed().toByteArray()
        }
        override fun terminal() = object : TerminalSurface {
            override fun run(cwd: String, argv: List<String>, timeoutMs: Long, maxBytes: Int, done: (TermRun) -> Unit): () -> Unit {
                commands.add(argv)
                done(TermRun(0, "out"))
                return {}
            }
        }
        override fun notifications() = object : NotifySurface {
            override fun post(plugin: String, pluginName: String, key: String, title: String, text: String): String? {
                posted.add(title)
                return null
            }
            override fun cancel(plugin: String, key: String) = Unit
        }
        override fun dialog(plugin: PluginManifest, dialog: PluginDialog, reply: (ApiResult) -> Unit) {
            val confirm = dialog as PluginDialog.Confirm
            questions.add(confirm.message)
            asked.add(confirm.ok)
            reply(ApiResult.Ok(allowPush))
        }
    }

    @After
    fun tearDown() {
        runner?.close()
    }

    private fun permission(name: String, scope: String? = null) =
        """{"name":"$name",${if (scope == null) "" else "\"scope\":\"$scope\","}"mode":"strict","reason":"r"}"""

    private val print = "function p(x) { console.log(x.ok ? JSON.stringify(x.value) : x.error.code + ' ' + (x.error.permission || '')); }"

    private fun manifest(vararg permissions: String) = PluginTestData.manifest(permissions = permissions.joinToString(",", "[", "]"))

    private fun start(code: String, vararg permissions: String) {
        assumeTrue("The script engine does not load here.", NativeJsEngine.available)
        val root = folder.newFolder()
        storeRoot = root
        val store = PluginStore(root)
        val zip = PluginTestData.zip("plugin.json" to manifest(*permissions), "main.js" to "$print $code")
        store.commit(store.stage(PluginTestData.stream(zip)).staged!!.token, emptySet())
        val prelude = File("src/main/assets/plugins/prelude.js").readText()
        val r = PluginRunner(store, { prelude }, NativeJsEngine, app, logs, clock = clock)
        runner = r
        r.appStarted()
        repeat(12) {
            r.await()
            clock.pump()
        }
    }

    private fun console(): List<String> = logs.entries(id).filter { it.kind == LogKind.CONSOLE }.map { it.text }

    private fun repository() = folder.newFolder("project").also { File(it, ".git").mkdir() }

    @Test
    fun readingTheClipboardDoesNotGiveWritingIt() {
        start(
            "var c = whatcode.clipboard; c.readText().then(p).then(function () { return c.writeText('x'); }).then(p);",
            permission("clipboard.read"),
        )
        assertEquals(listOf("\"secret\"", "permission_denied clipboard.write"), console())
        assertEquals("secret", copied)
    }

    @Test
    fun theCommitScopeDoesNotPush() {
        project = repository()
        start(
            "var g = whatcode.git; g.commit('m').then(p).then(function () { return g.push(); }).then(p)" +
                ".then(function () { return g.status(); }).then(p);",
            permission("git.write"),
        )
        assertEquals(listOf("null", "permission_denied git.write", "permission_denied git.read"), console())
        assertEquals(listOf("commit"), ran.map { it.first() })
    }

    @Test
    fun aPushRunsOnlyAfterThePersonSaysYes() {
        project = repository()
        start(
            "whatcode.git.push().then(p);",
            permission("git.write", "push"),
        )
        assertEquals(listOf("permission_denied git.write"), console())
        assertEquals(1, questions.size)
        assertTrue(ran.isEmpty())
    }

    @Test
    fun anAllowedPushIsAPlainOne() {
        project = repository()
        allowPush = true
        start("whatcode.git.push({ remote: 'origin', branch: 'main' }).then(p);", permission("git.write", "push"))
        assertEquals(listOf("null"), console())
        assertEquals(listOf("push", "--progress", "origin", "main"), ran.single())
    }

    @Test
    fun gitRefusesAForcedPushAndARepositoryAboveTheProject() {
        val top = repository()
        val closed = folder.newFolder("kept")
        fun plan(branch: String, root: File) =
            GitCalls.plan("git.push", mapOf("remote" to "origin", "branch" to branch), root.path, closed)
        assertNotNull(plan("main", top).plan)
        assertNull(plan("+main", top).plan)
        assertNull(plan("main", File(top, "sub").also { it.mkdir() }).plan)
    }

    @Test
    fun secretsAreKeptLockedAndOnlyWithThePermission() {
        start(
            "var s = whatcode.secrets; s.set('token', 'abc').then(p).then(function () { return s.get('token'); }).then(p);",
            permission("secrets"),
        )
        assertEquals(listOf("null", "\"abc\""), console())
        val file = File(File(storeRoot, id), "secrets.json").readText()
        assertFalse(file.contains("\"abc\""))
    }

    @Test
    fun nothingIsDoneWithoutThePermission() {
        project = repository()
        start("whatcode.secrets.keys().then(p); whatcode.notifications.post({ title: 't' }).then(p); whatcode.git.stage(['a']).then(p);")
        assertEquals(
            listOf("permission_denied git.write", "permission_denied notifications.post", "permission_denied secrets"),
            console().sorted(),
        )
        assertTrue(posted.isEmpty())
        assertTrue(ran.isEmpty())
    }

    @Test
    fun notificationsAreShownAndLimited() {
        start(
            "var n = whatcode.notifications; n.post({ title: 'a' }).then(p).then(function () { return n.post({ title: 'b' }); }).then(p);",
            permission("notifications.post"),
        )
        assertEquals(listOf("null", "quota_exceeded "), console())
        assertEquals(listOf("a"), posted)
        var now = 0L
        val limiter = NotificationLimiter({ now }, gapMs = 1, perHour = 2)
        assertNull(limiter.take())
        now = 10
        assertNull(limiter.take())
        now = 20
        assertNotNull(limiter.take())
        now = 3_600_010
        assertNull(limiter.take())
    }

    private fun terminalPermission(vararg programs: String) =
        """{"name":"terminal.run","scope":[${programs.joinToString(",") { "\"$it\"" }}],"mode":"strict","reason":"r"}"""

    @Test
    fun aCommandRunsOnlyAfterThePersonHasSeenItAndSaidYes() {
        project = repository()
        start("whatcode.terminal.run({ program: 'git', args: ['status'] }).then(p);", terminalPermission("git"))
        assertEquals(listOf("permission_denied terminal.run"), console())
        assertTrue(questions.single().contains("$ git status"))
        assertEquals(listOf("Run"), asked)
        assertTrue(commands.isEmpty())
    }

    @Test
    fun anAllowedCommandRunsExactlyAsShownAndAnotherProgramNeverDoes() {
        project = repository()
        allowPush = true
        start(
            "var t = whatcode.terminal; t.run({ program: 'git', args: ['log', '-1'] }).then(p)" +
                ".then(function () { return t.run({ program: 'sh', args: ['-c', 'x'] }); }).then(p);",
            terminalPermission("git"),
        )
        assertEquals(listOf("""{"exit":0,"output":"out","truncated":false,"timedOut":false}""", "permission_denied terminal.run"), console())
        assertEquals(listOf(listOf("git", "log", "-1")), commands)
        assertEquals(1, questions.size)
    }

    @Test
    fun runningNeedsThePermissionAndAnOpenProject() {
        project = repository()
        start("whatcode.terminal.run({ program: 'git' }).then(p);")
        assertEquals(listOf("permission_denied terminal.run"), console())
        assertTrue(questions.isEmpty())
        assertTrue(commands.isEmpty())
    }

    @Test
    fun runningCommandsAlwaysCarriesTheStrongestWarning() {
        fun review(vararg permissions: String) = PluginReview.of(PluginManifestFile.parse(manifest(*permissions)).manifest!!)
        val line = review(terminalPermission("git")).strong.single()
        assertTrue(line.warning!!.contains("does not limit"))
        assertTrue(review(terminalPermission("*")).strong.single().warning!!.contains("ANY program"))
    }

    @Test
    fun theDangerousOnesAreWarnedAboutStrongly() {
        fun review(vararg permissions: String) = PluginReview.of(PluginManifestFile.parse(manifest(*permissions)).manifest!!)
        val strong = review(permission("clipboard.read"), permission("git.write"), permission("secrets"))
            .strong.map { it.name }.sorted()
        assertEquals(listOf("clipboard.read", "git.write"), strong)
        assertTrue(review(permission("git.write", "push")).strong.single().warning!!.contains("PUSH"))
        val net = """{"name":"net.fetch","scope":["a.com"],"mode":"strict","reason":"r"}"""
        assertEquals(READ_AND_SEND, review(permission("git.read"), net).combined)
    }
}
