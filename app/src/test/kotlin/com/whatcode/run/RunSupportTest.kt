package com.whatcode.run

import com.whatcode.settings.ValueStore
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunSupportTest {

    private class MapStore : ValueStore {
        val map = HashMap<String, Any?>()
        override fun get(key: String): Any? = map[key]
        override fun put(key: String, value: Any?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    @Test
    fun wordsAreQuotedForTheShell() {
        assertEquals("'a b'", ShellQuote.word("a b"))
        assertEquals("'it'\\''s'", ShellQuote.word("it's"))
        assertEquals("'./-x'", ShellQuote.relative("-x"))
        assertEquals("a && b", ShellQuote.oneLine("  a\r\n&& b\n"))
    }

    @Test
    fun aChosenCommandIsRememberedAndForgotten() {
        val store = RunStore(MapStore())
        assertNull(store.get("/p"))
        store.set("/p", "npm run dev\n")
        store.set("/q/a.py", "python3 a.py")
        assertEquals("npm run dev", store.get("/p"))
        assertEquals(2, store.count())
        store.set("/p", "npm start")
        assertEquals("npm start", store.get("/p"))
        assertEquals(2, store.count())
        store.forget("/p")
        assertNull(store.get("/p"))
        assertEquals(1, store.count())
        store.set("/p", "   ")
        assertNull(store.get("/p"))
        store.forgetAll()
        assertEquals(0, store.count())
        assertNull(store.get("/q/a.py"))
    }

    @Test
    fun theLastLocalAddressIsFound() {
        val lines = listOf(
            "  VITE v5.0.0  ready in 300 ms",
            "  ➜  Local:   http://localhost:5173/",
            "  ➜  Network: use --host to expose",
        )
        assertEquals("http://localhost:5173/", LocalUrls.find(lines))
        assertEquals("http://127.0.0.1:8000/app", LocalUrls.find(listOf("Serving at http://127.0.0.1:8000/app.")))
        assertEquals("http://localhost:3000", LocalUrls.find(listOf("listening on http://0.0.0.0:3000")))
        assertEquals("http://localhost:8080", LocalUrls.find(listOf("http://[::]:8080")))
        assertEquals("http://localhost:9000", LocalUrls.find(listOf("http://localhost:2 and later http://localhost:9000")))
        assertEquals("http://localhost:9000", LocalUrls.find(listOf("http://localhost:3000", "http://localhost:9000")))
        assertNull(LocalUrls.find(listOf("https://example.com:443/", "no address here")))
    }

    @Test
    fun onlyLocalAddressesCount() {
        assertTrue(LocalUrls.isLocal("http://localhost:5173/x"))
        assertTrue(LocalUrls.isLocal("http://127.0.0.1:8000"))
        assertFalse(LocalUrls.isLocal("https://example.com/"))
        assertFalse(LocalUrls.isLocal("https://evil.com/?u=http://localhost:80"))
    }

    // ------------------------------------------------------------------ the static server

    private fun folder(): File = Files.createTempDirectory("static").toFile().apply {
        File(this, "index.html").writeText("<h1>home</h1>")
        File(this, "app.css").writeText("body{}")
        File(this, "sub").mkdir()
        File(this, "sub/page.html").writeText("sub")
        File(this, "sub/my file.txt").writeText("spaced")
        File(parentFile, "secret.txt").writeText("outside")
    }

    private fun get(port: Int, path: String, method: String = "GET", cookie: String? = null): Triple<Int, String, String?> {
        val c = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        c.requestMethod = method
        if (cookie != null) c.setRequestProperty("Cookie", cookie)
        return try {
            val code = c.responseCode
            val body = (if (code < 400) c.inputStream else c.errorStream)?.readBytes()?.toString(Charsets.UTF_8).orEmpty()
            Triple(code, body, c.contentType)
        } finally {
            c.disconnect()
        }
    }

    @Test
    fun theServerGivesFilesAndTheirTypes() {
        val root = folder()
        StaticServer(root).use { s ->
            assertEquals(Triple(200, "<h1>home</h1>", "text/html; charset=utf-8"), get(s.port, "/"))
            assertEquals(Triple(200, "body{}", "text/css; charset=utf-8"), get(s.port, "/app.css?v=2"))
            assertEquals(200, get(s.port, "/sub/page.html").first)
            assertEquals("spaced", get(s.port, "/sub/my%20file.txt").second)
            assertEquals(404, get(s.port, "/missing").first)
            assertEquals("", get(s.port, "/app.css", "HEAD").second)
            assertEquals(405, get(s.port, "/", "POST").first)
            assertTrue(get(s.port, "/sub/").second.contains("page.html"))
        }
    }

    @Test
    fun theServerNeverLeavesItsFolder() {
        val root = folder()
        StaticServer(root).use { s ->
            assertEquals(404, get(s.port, "/../secret.txt").first)
            assertEquals(404, get(s.port, "/%2e%2e/secret.txt").first)
            assertEquals(404, get(s.port, "/sub/%2e%2e/%2e%2e/secret.txt").first)
            assertEquals(404, get(s.port, "/%00").first)
        }
    }

    @Test
    fun aGuardedServerAnswersOnlyWithItsCookie() {
        val root = folder()
        StaticServer(root, "abc123").use { s ->
            assertEquals(403, get(s.port, "/").first)
            assertEquals(403, get(s.port, "/", cookie = "wc_run=wrong").first)
            assertEquals(403, get(s.port, "/", cookie = "x=wc_run=abc123").first)
            assertEquals(200, get(s.port, "/app.css", cookie = "theme=dark; wc_run=abc123").first)
        }
    }

    @Test
    fun mimeTypesComeFromTheEnding() {
        assertEquals("application/wasm", StaticServer.mime("a.WASM"))
        assertEquals("application/octet-stream", StaticServer.mime("a.unknown"))
        assertEquals("image/svg+xml", StaticServer.mime("logo.svg"))
    }
}
