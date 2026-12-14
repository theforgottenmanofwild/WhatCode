package com.whatcode.plugins.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files

/** The rules for a plugin's own web page: where it lives, what it may load, and what passes between it and the plugin. */
class WebPagePolicyTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val id = "com.example.todo-lens"

    @Test
    fun aPagePathStaysInsideThePlugin() {
        assertEquals("ui/main.html", WebPagePolicy.pagePath("ui/main.html"))
        assertEquals("ui/main.html", WebPagePolicy.pagePath("./ui/main.html"))
        assertEquals("a.HTM", WebPagePolicy.pagePath("a.HTM"))
        for (bad in listOf("", "../x.html", "a/../x.html", "/x.html", "a//b.html", "a/./b.html", "a\\b.html", "a%2e%2e/b.html", "x.js", "x.html\u0000", "a/".repeat(120) + "x.html")) {
            assertNull("\"$bad\" should be refused", WebPagePolicy.pagePath(bad))
        }
    }

    @Test
    fun anAddressIsOneThatNeverLeavesTheApp() {
        assertTrue(WebPagePolicy.HOST.endsWith(".invalid"))
        val url = WebPagePolicy.urlFor(id, "ui/main.html")
        assertEquals("https://${WebPagePolicy.HOST}/$id/ui/main.html", url)
        val t = WebPagePolicy.parseUrl(url)!!
        assertEquals(id, t.plugin)
        assertEquals("ui/main.html", t.path)
        // A query and a fragment are not part of the file.
        assertEquals("ui/main.html", WebPagePolicy.parseUrl("$url?x=1#top")!!.path)
    }

    @Test
    fun anythingThatIsNotAPluginPageAddressIsRefused() {
        val ok = WebPagePolicy.urlFor(id, "ui/main.html")
        for (bad in listOf(
            "http://${WebPagePolicy.HOST}/$id/a.html", "https://example.com/$id/a.html", "https://${WebPagePolicy.HOST}.evil.com/$id/a.html",
            "https://${WebPagePolicy.HOST}/", "https://${WebPagePolicy.HOST}/$id", "https://${WebPagePolicy.HOST}/$id/../x.html",
            "https://${WebPagePolicy.HOST}/Not A Plugin/a.html", "file:///data/a.html", "data:text/html,hi", "javascript:alert(1)", "about:blank",
        )) {
            assertNull("\"$bad\" should be refused", WebPagePolicy.parseUrl(bad))
            assertFalse(WebPagePolicy.allows(bad, id))
        }
        assertTrue(WebPagePolicy.allows(ok, id))
    }

    @Test
    fun aPageCanLoadOnlyFilesOfItsOwnPlugin() {
        assertTrue(WebPagePolicy.allows(WebPagePolicy.urlFor(id, "ui/app.js"), id))
        assertTrue(WebPagePolicy.allows(WebPagePolicy.urlFor(id, "img/a.png"), id))
        assertFalse(WebPagePolicy.allows(WebPagePolicy.urlFor("com.example.other", "ui/app.js"), id))
        assertFalse(WebPagePolicy.allows(WebPagePolicy.urlFor(id, "run.exe"), id))
        assertFalse(WebPagePolicy.allows(WebPagePolicy.urlFor(id, "noextension"), id))
    }

    @Test
    fun theTypesOfFilesAreFewAndKnown() {
        assertEquals("text/html", WebPagePolicy.mimeFor("a/b.html"))
        assertEquals("text/javascript", WebPagePolicy.mimeFor("a.JS"))
        assertEquals("image/svg+xml", WebPagePolicy.mimeFor("a.svg"))
        assertNull(WebPagePolicy.mimeFor("a.exe"))
        assertNull(WebPagePolicy.mimeFor("a"))
    }

    @Test
    fun theContentSecurityPolicyAllowsNoNetwork() {
        val csp = WebPagePolicy.CSP
        assertTrue(csp.startsWith("default-src 'none'"))
        for (needed in listOf("connect-src 'none'", "frame-src 'none'", "object-src 'none'", "form-action 'none'", "base-uri 'none'")) {
            assertTrue(needed, csp.contains(needed))
        }
        assertFalse(csp.contains("http"))
        assertFalse(csp.contains("*"))
    }

    // ------------------------------------------------------------------ files

    @Test
    fun aFileIsFoundOnlyInsideThePluginsFolder() {
        val dir = folder.newFolder("plugin")
        File(dir, "ui").mkdirs()
        File(dir, "ui/main.html").writeText("<p>hi</p>")
        File(folder.root, "secret.txt").writeText("secret")
        assertEquals("<p>hi</p>", WebPagePolicy.resolve(dir, "ui/main.html")!!.readText())
        assertNull(WebPagePolicy.resolve(dir, "ui/missing.html"))
        assertNull(WebPagePolicy.resolve(dir, "ui"))
        assertNull(WebPagePolicy.resolve(dir, "../secret.txt"))
        assertNull(WebPagePolicy.resolve(dir, "/secret.txt"))
    }

    @Test
    fun aLinkThatLeadsOutOfTheFolderIsNotFollowed() {
        val dir = folder.newFolder("plugin")
        val secret = File(folder.root, "secret.txt").apply { writeText("secret") }
        val link = File(dir, "link.html")
        try {
            Files.createSymbolicLink(link.toPath(), secret.toPath())
        } catch (e: Exception) {
            org.junit.Assume.assumeNoException("Links cannot be made here.", e)
        }
        assertNull(WebPagePolicy.resolve(dir, "link.html"))
    }

    @Test
    fun aFileThatIsTooLargeIsRefused() {
        val dir = folder.newFolder("plugin")
        val big = File(dir, "big.html")
        RandomAccessFile(big, "rw").use { it.setLength(WebPagePolicy.MAX_FILE_BYTES + 1) }
        assertNull(WebPagePolicy.resolve(dir, "big.html"))
        val fits = File(dir, "fits.html")
        RandomAccessFile(fits, "rw").use { it.setLength(WebPagePolicy.MAX_FILE_BYTES) }
        assertNotNull(WebPagePolicy.resolve(dir, "fits.html"))
    }

    // ------------------------------------------------------------------ messages

    @Test
    fun aMessageFromThePageIsJsonOfASensibleSize() {
        assertEquals(mapOf("a" to 1L), (WebPagePolicy.fromPage("""{"a":1}""")!!.value as Map<*, *>))
        assertEquals(null, WebPagePolicy.fromPage("null")!!.value)
        assertNull(WebPagePolicy.fromPage("{not json"))
        assertNull(WebPagePolicy.fromPage(""))
        assertNull(WebPagePolicy.fromPage("\"" + "x".repeat(WebPagePolicy.MAX_MESSAGE_CHARS) + "\""))
    }

    @Test
    fun aMessageToThePageIsHandedOverAsText() {
        val script = WebPagePolicy.toPage(mapOf("text" to "he said \"hi\"</script>\u2028"))
        assertTrue(script.startsWith("window.__wcDeliver&&window.__wcDeliver(\""))
        // Nothing in it can end the string or the script, or be read as a line break.
        assertFalse(script.contains('\u2028'))
        assertFalse(script.contains('\n'))
        assertTrue(script.contains("\\\\\\\"hi\\\\\\\""))
    }

    @Test
    fun thePageGetsAShimInFrontOfEverythingItRuns() {
        val shim = "<script>${WebPagePolicy.SHIM}</script>"
        assertEquals("<html><head>$shim<title>x</title></head></html>", WebPagePolicy.serve("<html><head><title>x</title></head></html>"))
        assertEquals("<html><HEAD lang=\"en\">$shim</HEAD></html>", WebPagePolicy.serve("<html><HEAD lang=\"en\"></HEAD></html>"))
        assertEquals("${shim}<p>hi</p>", WebPagePolicy.serve("<p>hi</p>"))
        // A <header> is not a <head>.
        assertEquals("${shim}<header>x</header>", WebPagePolicy.serve("<header>x</header>"))
        assertTrue(WebPagePolicy.SHIM.contains(WebPagePolicy.BRIDGE))
        // The page loses its own handle on the bridge at once, and gets only send and onMessage.
        assertTrue(WebPagePolicy.SHIM.contains("delete window.${WebPagePolicy.BRIDGE}"))
        assertTrue(WebPagePolicy.SHIM.contains("Object.freeze"))
    }

    @Test
    fun `the shim takes peer connections away before anything of the page runs`() {
        val served = WebPagePolicy.serve("<html><head><script>own()</script></head></html>")
        assertTrue(served.indexOf("RTCPeerConnection") in 0 until served.indexOf("own()"))
    }
}
