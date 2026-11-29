package com.whatcode.terminal

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom

/** The server programs the app ships and the commands that put one into Termux and start it. No Android here. */
object ServerFiles {
    val ARCHES = listOf("aarch64", "arm", "x86_64", "i686")
    const val DIR = "terminal-server"
    const val TERMUX_HOME = "/data/data/com.termux/files/home"
    const val TERMUX_BASH = "/data/data/com.termux/files/usr/bin/bash"
    const val BINARY = "$TERMUX_HOME/.whatcode/bin/wcterm"
    const val SETUP_COMMAND = "mkdir -p ~/.termux && echo \"allow-external-apps=true\" >> ~/.termux/termux.properties"

    /** The folder of the binary for what `uname -m` said, or null. */
    fun arch(uname: String): String? = when (uname) {
        "aarch64", "arm64" -> "aarch64"
        "arm", "armv7l", "armv8l", "armv7a" -> "arm"
        "x86_64" -> "x86_64"
        "i686", "i386", "x86" -> "i686"
        else -> null
    }

    /** True when the app ships a newer server than the one [installed]. */
    fun needsCopy(installed: String?, shipped: String): Boolean {
        val have = installed?.toIntOrNull() ?: return true
        val want = shipped.toIntOrNull() ?: return installed != shipped
        return want > have
    }

    fun sha256(data: ByteArray): String = TermuxRelease.hex(MessageDigest.getInstance("SHA-256").digest(data))

    /** Downloads the program from the app, checks it, and only then puts it in place. */
    fun installScript(baseUrl: String, version: String): String {
        require(version.matches(Regex("[A-Za-z0-9._-]+")))
        return """
            set -e
            d="${'$'}HOME/.whatcode/bin"
            mkdir -p "${'$'}d"
            chmod 700 "${'$'}HOME/.whatcode" "${'$'}d"
            cd "${'$'}d"
            command -v curl >/dev/null || { echo "curl is not installed in Termux. Run: pkg install curl" >&2; exit 4; }
            curl -fsS --noproxy '*' --max-time 60 -o wcterm.new "$baseUrl/wcterm"
            sum=${'$'}(curl -fsS --noproxy '*' --max-time 20 "$baseUrl/wcterm.sha256")
            if [ "${'$'}(sha256sum wcterm.new | cut -d' ' -f1)" != "${'$'}{sum%% *}" ]; then
              rm -f wcterm.new
              echo "The copy does not match its checksum" >&2
              exit 3
            fi
            chmod 700 wcterm.new
            mv -f wcterm.new wcterm
            echo "$version" > wcterm.version
        """.trimIndent()
    }

    fun startArguments(endpoint: Endpoint, keepSeconds: Int): List<String> =
        listOf("-port", endpoint.port.toString(), "-token", endpoint.token, "-keep", keepSeconds.toString())

    fun newToken(): String = TermuxRelease.hex(ByteArray(24).also { SecureRandom().nextBytes(it) })
}

/**
 * Serves one program and its checksum on the loopback address, on a port the system picks, under an address only the
 * caller knows. [serve] returns, with the port closed, as soon as both were fetched or [close] was called.
 */
class OneShotServer(private val program: ByteArray) : AutoCloseable {
    private val socket = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
    private val secret = ServerFiles.newToken()

    val baseUrl: String = "http://127.0.0.1:${socket.localPort}/$secret"

    /** True if both files were handed out before [timeoutMs] passed without a request. */
    fun serve(timeoutMs: Int = 90_000): Boolean {
        val left = hashMapOf(
            "/$secret/wcterm" to program,
            "/$secret/wcterm.sha256" to (ServerFiles.sha256(program) + "  wcterm\n").toByteArray(),
        )
        try {
            socket.soTimeout = timeoutMs
            while (left.isNotEmpty()) {
                socket.accept().use { client ->
                    client.soTimeout = 10_000
                    val reader = client.getInputStream().bufferedReader()
                    val request = reader.readLine().orEmpty().split(' ')
                    while (!reader.readLine().isNullOrEmpty()) Unit
                    val path = request.getOrNull(1)
                    val body = if (request.firstOrNull() == "GET") left[path] else null
                    val out = client.getOutputStream()
                    val head = if (body != null) "200 OK" else "404 Not Found"
                    out.write("HTTP/1.1 $head\r\nContent-Length: ${body?.size ?: 0}\r\nConnection: close\r\n\r\n".toByteArray())
                    if (body != null) out.write(body)
                    out.flush()
                    if (body != null) left.remove(path)
                }
            }
            return true
        } catch (_: SocketTimeoutException) {
            return false
        } catch (_: IOException) {
            return left.isEmpty()
        } finally {
            close()
        }
    }

    override fun close() {
        runCatching { socket.close() }
    }
}
