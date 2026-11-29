package com.whatcode.run

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Serves a folder over HTTP on this phone only (127.0.0.1, a port the system picks), so that a page opened in the
 * in-app web view finds its own styles, scripts and images next to it. It never leaves [root]. When [token] is
 * given, only a request that carries the cookie `wc_run=<token>` is answered, so another app on the phone cannot read
 * the folder through the port. No Android here (unit tested).
 */
class StaticServer(private val root: File, private val token: String? = null) : Closeable {

    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val pool = Executors.newCachedThreadPool { Thread(it, "static-server").apply { isDaemon = true } }
    private val base = root.canonicalFile

    @Volatile private var closed = false

    val port: Int get() = server.localPort

    init {
        pool.execute {
            while (!closed) {
                val socket = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                pool.execute { serve(socket) }
            }
        }
    }

    override fun close() {
        closed = true
        runCatching { server.close() }
        pool.shutdownNow()
    }

    private fun serve(socket: Socket) {
        socket.use {
            it.soTimeout = 15_000
            try {
                val input = BufferedInputStream(it.getInputStream())
                val request = readHead(input) ?: return
                val out = it.getOutputStream()
                val parts = request.lineSequence().first().split(' ')
                if (parts.size < 2) return respond(out, 400, "Bad Request", "text/plain", "Bad request".toByteArray(), true)
                val head = parts[0] == "HEAD"
                if (token != null && !carriesToken(request, token)) {
                    return respond(out, 403, "Forbidden", "text/plain", "Forbidden".toByteArray(), head)
                }
                if (parts[0] != "GET" && !head) {
                    return respond(out, 405, "Method Not Allowed", "text/plain", "Only GET and HEAD".toByteArray(), false)
                }
                answer(out, parts[1], head)
            } catch (_: IOException) {
            }
        }
    }

    private fun answer(out: OutputStream, target: String, head: Boolean) {
        val file = resolve(target)
        when {
            file == null -> respond(out, 404, "Not Found", "text/plain", "Not found".toByteArray(), head)
            file.isDirectory -> {
                val index = listOf("index.html", "index.htm").map { File(file, it) }.firstOrNull { it.isFile }
                if (index != null) send(out, index, head)
                else respond(out, 200, "OK", "text/html; charset=utf-8", listing(file, target).toByteArray(), head)
            }
            else -> send(out, file, head)
        }
    }

    /** True when one of the request's Cookie headers holds `wc_run=<token>`. */
    private fun carriesToken(request: String, token: String): Boolean =
        request.lineSequence().filter { it.startsWith("cookie:", ignoreCase = true) }.any { line ->
            line.substringAfter(':').split(';').any { it.trim() == "$COOKIE=$token" }
        }

    /** The file or folder a request names, or null when there is none or it lies outside the served folder. */
    internal fun resolve(target: String): File? {
        val path = try {
            URLDecoder.decode(target.substringBefore('?').substringBefore('#').replace("+", "%2B"), "UTF-8")
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (path.contains('\u0000')) return null
        val file = File(base, path.trimStart('/')).canonicalFile
        val inside = file.path == base.path || file.path.startsWith(base.path.trimEnd('/') + "/")
        return if (inside && file.exists()) file else null
    }

    private fun send(out: OutputStream, file: File, head: Boolean) {
        val length = file.length()
        out.write(header(200, "OK", mime(file.name), length).toByteArray())
        if (!head) file.inputStream().use { copy(it, out) }
        out.flush()
    }

    private fun respond(out: OutputStream, code: Int, text: String, type: String, body: ByteArray, head: Boolean) {
        out.write(header(code, text, type, body.size.toLong()).toByteArray())
        if (!head) out.write(body)
        out.flush()
    }

    private fun header(code: Int, text: String, type: String, length: Long) =
        "HTTP/1.1 $code $text\r\nContent-Type: $type\r\nContent-Length: $length\r\nCache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"

    private fun copy(input: InputStream, out: OutputStream) {
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
        }
    }

    private fun readHead(input: InputStream): String? {
        val text = StringBuilder()
        while (text.length < 16 * 1024) {
            val b = input.read()
            if (b < 0) return null
            text.append(b.toChar())
            if (text.endsWith("\r\n\r\n") || text.endsWith("\n\n")) return text.toString()
        }
        return null
    }

    private fun listing(folder: File, target: String): String {
        val shown = target.substringBefore('?').let { if (it.endsWith("/")) it else "$it/" }
        val rows = (folder.listFiles() ?: emptyArray()).sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase(Locale.ROOT) }))
            .joinToString("\n") { f ->
                val name = f.name + if (f.isDirectory) "/" else ""
                "<li><a href=\"${escape(shown)}${escape(java.net.URLEncoder.encode(f.name, "UTF-8").replace("+", "%20"))}${if (f.isDirectory) "/" else ""}\">${escape(name)}</a></li>"
            }
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
            "<title>${escape(shown)}</title></head><body><h3>${escape(shown)}</h3><ul>$rows</ul></body></html>"
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    companion object {
        /** The cookie that must carry the token. */
        const val COOKIE = "wc_run"

        private val TYPES = mapOf(
            "html" to "text/html; charset=utf-8", "htm" to "text/html; charset=utf-8", "css" to "text/css; charset=utf-8",
            "js" to "text/javascript; charset=utf-8", "mjs" to "text/javascript; charset=utf-8",
            "json" to "application/json; charset=utf-8", "map" to "application/json; charset=utf-8",
            "svg" to "image/svg+xml", "png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg",
            "gif" to "image/gif", "webp" to "image/webp", "ico" to "image/x-icon", "avif" to "image/avif",
            "txt" to "text/plain; charset=utf-8", "md" to "text/plain; charset=utf-8", "xml" to "application/xml; charset=utf-8",
            "wasm" to "application/wasm", "woff" to "font/woff", "woff2" to "font/woff2", "ttf" to "font/ttf", "otf" to "font/otf",
            "mp3" to "audio/mpeg", "wav" to "audio/wav", "ogg" to "audio/ogg", "mp4" to "video/mp4", "webm" to "video/webm",
            "pdf" to "application/pdf",
        )

        fun mime(name: String): String = TYPES[name.substringAfterLast('.', "").lowercase(Locale.ROOT)] ?: "application/octet-stream"
    }
}
