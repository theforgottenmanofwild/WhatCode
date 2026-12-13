package com.whatcode.terminal

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.util.Base64

/** Where the server listens and the secret it wants. */
data class Endpoint(val port: Int, val token: String)

/** Plain HTTP to the server on this phone, over a socket so that nothing but the loopback address is ever reached. */
object LocalHttp {
    class Response(val status: Int, val body: String)

    fun request(port: Int, method: String, path: String, token: String, body: String = "", timeoutMs: Int = 3000): Response {
        Socket().use { s ->
            s.connect(InetSocketAddress("127.0.0.1", port), timeoutMs)
            s.soTimeout = timeoutMs
            val data = body.toByteArray()
            val head = "$method $path HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nX-WCTerm-Token: $token\r\n" +
                "Content-Length: ${data.size}\r\nConnection: close\r\n\r\n"
            s.getOutputStream().apply {
                write(head.toByteArray())
                write(data)
                flush()
            }
            return parse(s.getInputStream().readBytes())
        }
    }

    fun parse(text: String): Response = parse(text.toByteArray(Charsets.UTF_8))

    /**
     * Reads a whole answer. The server sends a short body with a length, but a longer one (a long list of jobs, a long
     * log) in chunks, so the chunks are put together here, as bytes, before the text is read as UTF-8.
     */
    fun parse(raw: ByteArray): Response {
        val end = indexOfBlankLine(raw)
        val head = String(raw, 0, if (end < 0) raw.size else end, Charsets.ISO_8859_1)
        val status = head.substringBefore("\r\n").split(' ').getOrNull(1)?.toIntOrNull()
            ?: throw IOException("Not an HTTP answer")
        if (end < 0) return Response(status, "")
        val body = raw.copyOfRange(end + 4, raw.size)
        val chunked = head.lineSequence().drop(1).any {
            it.substringBefore(':').trim().equals("Transfer-Encoding", ignoreCase = true) &&
                it.substringAfter(':').contains("chunked", ignoreCase = true)
        }
        return Response(status, (if (chunked) unchunk(body) else body).toString(Charsets.UTF_8))
    }

    private fun indexOfBlankLine(b: ByteArray): Int {
        for (i in 0..b.size - 4) {
            if (b[i] == CR && b[i + 1] == LF && b[i + 2] == CR && b[i + 3] == LF) return i
        }
        return -1
    }

    private fun unchunk(b: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var at = 0
        while (true) {
            var eol = at
            while (eol + 1 < b.size && !(b[eol] == CR && b[eol + 1] == LF)) eol++
            if (eol + 1 >= b.size) throw IOException("The answer ended in the middle of a chunk")
            val size = String(b, at, eol - at, Charsets.ISO_8859_1).substringBefore(';').trim().toIntOrNull(16)
            if (size == null || size < 0) throw IOException("The answer has a chunk with no size")
            at = eol + 2
            if (size == 0) return out.toByteArray()
            if (at + size > b.size) throw IOException("The answer ended in the middle of a chunk")
            out.write(b, at, size)
            at += size + 2
        }
    }

    private const val CR = '\r'.code.toByte()
    private const val LF = '\n'.code.toByte()
}

/** The server answered the upgrade with something other than 101: [status] is the HTTP status it gave. */
class WebSocketRefused(val status: Int, line: String) : IOException("The server refused the connection: $line")

/**
 * A small WebSocket client: masked frames out, whole messages in. [send] may be called from any one thread at a time.
 * A message of more than [maxMessage] bytes ends the connection.
 */
class WebSocket(
    input: InputStream,
    private val out: OutputStream,
    private val socket: Socket? = null,
    private val maxMessage: Long = MAX_MESSAGE,
) {
    class Message(val binary: Boolean, val data: ByteArray)

    private val input = DataInputStream(input)
    private val random = SecureRandom()

    fun sendBinary(data: ByteArray) = send(BINARY, data)
    fun sendText(text: String) = send(TEXT, text.toByteArray())

    @Synchronized
    private fun send(op: Int, data: ByteArray) {
        val head = ByteArrayOutputStream()
        head.write(0x80 or op)
        when {
            data.size < 126 -> head.write(0x80 or data.size)
            data.size < 65536 -> {
                head.write(0x80 or 126)
                head.write(data.size shr 8)
                head.write(data.size and 0xFF)
            }
            else -> {
                head.write(0x80 or 127)
                for (shift in 56 downTo 0 step 8) head.write(((data.size.toLong() shr shift) and 0xFF).toInt())
            }
        }
        val mask = ByteArray(4).also { random.nextBytes(it) }
        head.write(mask)
        val masked = ByteArray(data.size) { (data[it].toInt() xor mask[it and 3].toInt()).toByte() }
        out.write(head.toByteArray())
        out.write(masked)
        out.flush()
    }

    /** The next message, or null once the server closed the connection. Pings are answered on the way. */
    fun read(): Message? {
        var kind = 0
        val whole = ByteArrayOutputStream()
        while (true) {
            val first = input.read()
            if (first < 0) return null
            val second = input.readUnsignedByte()
            val fin = first and 0x80 != 0
            val op = first and 0x0F
            var length = (second and 0x7F).toLong()
            if (length == 126L) length = input.readUnsignedShort().toLong()
            else if (length == 127L) length = input.readLong()
            if (length < 0 || length + whole.size() > maxMessage) throw IOException("Message too big")
            val mask = if (second and 0x80 != 0) ByteArray(4).also { input.readFully(it) } else null
            val data = ByteArray(length.toInt())
            input.readFully(data)
            if (mask != null) for (i in data.indices) data[i] = (data[i].toInt() xor mask[i and 3].toInt()).toByte()
            when (op) {
                CLOSE -> return null
                PING -> send(PONG, data)
                PONG -> {}
                TEXT, BINARY, CONTINUATION -> {
                    if (op != CONTINUATION) kind = op
                    whole.write(data)
                    if (fin) return Message(kind == BINARY, whole.toByteArray())
                }
                else -> throw IOException("Unknown frame $op")
            }
        }
    }

    /** Makes a [read] that gets nothing for [ms] milliseconds fail with a timeout (0: wait for ever, the default). */
    fun setReadTimeout(ms: Int) {
        runCatching { socket?.soTimeout = ms }
    }

    fun close() {
        runCatching { send(CLOSE, ByteArray(0)) }
        runCatching { socket?.close() }
    }

    companion object {
        private const val CONTINUATION = 0
        private const val TEXT = 1
        private const val BINARY = 2
        private const val CLOSE = 8
        private const val PING = 9
        private const val PONG = 10
        private const val MAX_MESSAGE = 4L * 1024 * 1024

        fun connect(port: Int, path: String, timeoutMs: Int = 3000, maxMessage: Long = MAX_MESSAGE): WebSocket {
            val socket = Socket()
            try {
                socket.connect(InetSocketAddress("127.0.0.1", port), timeoutMs)
                socket.soTimeout = timeoutMs
                socket.tcpNoDelay = true
                val key = Base64.getEncoder().encodeToString(ByteArray(16).also { SecureRandom().nextBytes(it) })
                val out = socket.getOutputStream()
                out.write(
                    ("GET $path HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                        "Sec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n\r\n").toByteArray()
                )
                out.flush()
                val input = BufferedInputStream(socket.getInputStream())
                val status = readHeaderLine(input)
                val code = status.split(' ').getOrNull(1)
                if (code != "101") throw WebSocketRefused(code?.toIntOrNull() ?: 0, status)
                while (readHeaderLine(input).isNotEmpty()) Unit
                socket.soTimeout = 0
                return WebSocket(input, out, socket, maxMessage)
            } catch (e: IOException) {
                runCatching { socket.close() }
                throw e
            }
        }

        private fun readHeaderLine(input: InputStream): String {
            val line = StringBuilder()
            while (true) {
                val c = input.read()
                if (c < 0) throw EOFException("Connection closed")
                if (c == '\n'.code) return line.toString().trimEnd('\r')
                if (line.length > 8192) throw IOException("Header too long")
                line.append(c.toChar())
            }
        }
    }
}
