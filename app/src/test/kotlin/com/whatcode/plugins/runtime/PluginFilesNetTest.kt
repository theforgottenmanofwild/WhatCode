package com.whatcode.plugins.runtime

import com.whatcode.plugins.DeclaredPermission
import com.whatcode.plugins.PluginManifest
import com.whatcode.plugins.PluginReview
import com.whatcode.plugins.PluginStore
import com.whatcode.plugins.PluginTestData
import com.whatcode.plugins.READ_AND_SEND
import com.whatcode.plugins.api.ActiveFile
import com.whatcode.plugins.api.NetResponse
import com.whatcode.plugins.api.PluginApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** `whatcode.fs` and `whatcode.net` from a script with the real engine, and the warning for having both. */
class PluginFilesNetTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val id = "com.example.todo-lens"
    private val logs = PluginLogs()
    private val clock = TestClock()
    private var runner: PluginRunner? = null
    private var project: File? = null
    private var asked = 0
    private val requested = ArrayList<String>()

    private val app = object : PluginApp {
        override fun activeFile(reply: (ActiveFile?) -> Unit) = reply(null)
        override fun projectFolder(reply: (String?) -> Unit) = reply(project?.path)
        override fun askFirstUse(plugin: PluginManifest, permission: DeclaredPermission, reply: (Boolean?) -> Unit) {
            asked++
            reply(true)
        }
    }

    @After
    fun tearDown() {
        runner?.close()
    }

    private val read = """{"name":"fs.read","mode":"strict","reason":"r"}"""
    private val write = """{"name":"fs.write","mode":"strict","reason":"r"}"""
    private val net = """{"name":"net.fetch","scope":["a.com"],"mode":"strict","reason":"r"}"""
    private val print = "function p(x) { console.log(x.ok ? JSON.stringify(x.value) : x.error.code + ' ' + (x.error.permission || '')); }"

    private fun manifest(vararg permissions: String) = PluginTestData.manifest(permissions = permissions.joinToString(",", "[", "]"))

    private fun start(code: String, vararg permissions: String) {
        assumeTrue("The script engine does not load here.", NativeJsEngine.available)
        val store = PluginStore(folder.newFolder())
        val zip = PluginTestData.zip("plugin.json" to manifest(*permissions), "main.js" to "$print $code")
        val staged = store.stage(PluginTestData.stream(zip)).staged!!
        store.commit(staged.token, emptySet())
        val prelude = File("src/main/assets/plugins/prelude.js").readText()
        val r = PluginRunner(
            store, { prelude }, NativeJsEngine, app, logs, clock = clock,
            net = { request, _ -> requested.add(request.url); NetResponse(200, emptyMap(), "hi".toByteArray()) },
            netThreads = { it.run() },
        )
        runner = r
        r.appStarted()
        repeat(12) {
            r.await()
            clock.pump()
        }
    }

    private fun console(): List<String> = logs.entries(id).filter { it.kind == LogKind.CONSOLE }.map { it.text }

    @Test
    fun aPluginWorksWithTheFilesOfTheProject() {
        project = folder.newFolder("project")
        start(
            "var f = whatcode.fs; f.write('a.txt', 'one').then(p).then(function () { return f.read('a.txt'); }).then(p)" +
                ".then(function () { return f.list(); }).then(p).then(function () { return f.delete('a.txt'); }).then(p)" +
                ".then(function () { return f.read('../x'); }).then(p);",
            read, write,
        )
        assertEquals(
            listOf("null", "\"one\"", """[{"name":"a.txt","type":"file","size":3}]""", "true", "permission_denied fs.read"),
            console(),
        )
    }

    @Test
    fun readingDoesNotGiveWritingAndNothingWorksWithoutAProject() {
        start("whatcode.fs.write('a', 'b').then(p); whatcode.fs.read('a').then(p); whatcode.net.fetch('https://a.com/').then(p);", read)
        assertEquals(listOf("permission_denied fs.write", "permission_denied net.fetch", "unavailable "), console().sorted())
        assertTrue(requested.isEmpty())
    }

    @Test
    fun fetchIsAskedAboutOnceAndReachesOnlyListedSites() {
        start(
            "whatcode.net.fetch('https://a.com/x').then(function (r) { console.log(r.value.text); })" +
                ".then(function () { return whatcode.net.fetch('https://evil.com/'); }).then(p);",
            net,
        )
        assertEquals(listOf("hi", "permission_denied net.fetch"), console())
        assertEquals(listOf("https://a.com/x"), requested)
        assertEquals(1, asked)
    }

    @Test
    fun readingFilesAndTheInternetTogetherIsWarnedAbout() {
        fun review(vararg permissions: String) =
            PluginReview.of(com.whatcode.plugins.PluginManifestFile.parse(manifest(*permissions)).manifest!!)
        assertEquals(READ_AND_SEND, review(read, net).strongItems.first())
        assertNull(review(read, write).combined)
        assertNull(review(net).combined)
    }
}
