package com.whatcode.terminal

import com.whatcode.lsp.Json
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URLEncoder
import java.util.concurrent.LinkedBlockingQueue

/**
 * A program the terminal server runs without a terminal. The app gives everything whole (the program with its full
 * path, its environment and its folder), because it knows which environment, Termux or the built-in Linux, the program
 * belongs in. [leaseSeconds] ends the job when the app has not been heard from for that long (0: no lease).
 */
data class JobSpec(
    val id: String,
    val kind: String,
    val name: String,
    val belongsTo: String,
    val argv: List<String>,
    val env: Map<String, String> = emptyMap(),
    val cwd: String = "",
    val leaseSeconds: Int = 0,
) {
    fun toJson(): String = Json.write(
        linkedMapOf(
            "id" to id, "kind" to kind, "name" to name, "belongsTo" to belongsTo, "argv" to argv,
            "env" to env, "cwd" to cwd, "leaseSeconds" to leaseSeconds.toLong(),
        )
    )
}

/** One line of the server's list of what it runs. */
data class JobRow(
    val id: String,
    val kind: String,
    val name: String,
    val belongsTo: String,
    val pid: Int,
    val startTicks: Long,
    val startedAtMs: Long,
    val status: String,
    val exitCode: Int,
    val rssKb: Long,
    val hasLog: Boolean,
    val busy: Boolean,
)

/** What the server says over the job connection. */
sealed class JobMessage {
    class Started(val id: String, val pid: Int, val startTicks: Long) : JobMessage()
    class Exit(val code: Int) : JobMessage()
    class Failed(val message: String) : JobMessage()
    object Pong : JobMessage()
}

/** The words of the /job, /jobs, /jobs/stop and /jobs/log endpoints. No Android here (unit tested). */
object JobProtocol {

    fun socketPath(token: String): String = "/job?token=" + URLEncoder.encode(token, "UTF-8")

    fun message(text: String): JobMessage? {
        val m = runCatching { Json.parse(text) }.getOrNull() as? Map<*, *> ?: return null
        return when (m["type"]) {
            "started" -> JobMessage.Started(m["id"] as? String ?: "", num(m["pid"]).toInt(), num(m["startTicks"]))
            "exit" -> JobMessage.Exit(num(m["code"]).toInt())
            "error" -> JobMessage.Failed(m["message"] as? String ?: "The program could not be started.")
            "pong" -> JobMessage.Pong
            else -> null
        }
    }

    fun rows(body: String): List<JobRow>? {
        val root = runCatching { Json.parse(body.trim()) }.getOrNull() as? Map<*, *> ?: return null
        val list = root["processes"] as? List<*> ?: return null
        return list.mapNotNull { row ->
            val m = row as? Map<*, *> ?: return@mapNotNull null
            JobRow(
                id = m["id"] as? String ?: return@mapNotNull null,
                kind = m["kind"] as? String ?: "job",
                name = m["name"] as? String ?: "",
                belongsTo = m["belongsTo"] as? String ?: "",
                pid = num(m["pid"]).toInt(),
                startTicks = num(m["startTicks"]),
                startedAtMs = num(m["startedAt"]),
                status = m["status"] as? String ?: "running",
                exitCode = num(m["exitCode"]).toInt(),
                rssKb = num(m["rssKb"]),
                hasLog = m["hasLog"] == true,
                busy = m["busy"] == true,
            )
        }
    }

    /** True when the answer to /jobs/stop says something was found to stop. */
    fun stopFound(body: String): Boolean = (runCatching { Json.parse(body.trim()) }.getOrNull() as? Map<*, *>)?.get("found") == true

    fun stopPath(id: String, force: Boolean): String = "/jobs/stop?id=" + URLEncoder.encode(id, "UTF-8") + if (force) "&force=1" else ""

    fun logPath(id: String, offset: Long, max: Int): String = "/jobs/log?id=" + URLEncoder.encode(id, "UTF-8") + "&offset=$offset&max=$max"

    private fun num(v: Any?): Long = when (v) {
        is Long -> v
        is Int -> v.toLong()
        is Double -> v.toLong()
        else -> 0L
    }
}

/**
 * The job connection as a pair of streams: what the program writes comes out of [input], what is written to [output]
 * goes to the program. The reading thread also takes the server's messages: [onStarted] when the program has started,
 * [onExit] once when it ended (the stream then ends too). A connection that drops counts as the program ending.
 * No Android here (unit tested over pipes).
 */
class JobPipe(private val ws: WebSocket) : Closeable {
    private val queue = LinkedBlockingQueue<ByteArray>()
    private val endMark = ByteArray(0)

    @Volatile var started: JobMessage.Started? = null
        private set
    @Volatile var exitCode: Int? = null
        private set
    @Volatile var error: String? = null
        private set
    @Volatile var onStarted: (JobMessage.Started) -> Unit = {}
    @Volatile var onExit: (code: Int?, error: String?) -> Unit = { _, _ -> }
    @Volatile private var closed = false
    private val finished = Any()
    private var told = false

    val input: InputStream = object : InputStream() {
        private var chunk = ByteArray(0)
        private var at = 0

        private fun fill(): Boolean {
            while (at >= chunk.size) {
                val next = queue.take()
                if (next === endMark) {
                    queue.put(endMark)
                    return false
                }
                chunk = next
                at = 0
            }
            return true
        }

        override fun read(): Int = if (fill()) chunk[at++].toInt() and 0xFF else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (!fill()) return -1
            val n = minOf(len, chunk.size - at)
            System.arraycopy(chunk, at, b, off, n)
            at += n
            return n
        }

        override fun close() = this@JobPipe.close()
    }

    val output: OutputStream = object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (closed) throw IOException("The program has ended")
            ws.sendBinary(b.copyOfRange(off, off + len))
        }

        override fun close() = this@JobPipe.close()
    }

    fun start() {
        Thread({ pump() }, "job-pipe").apply { isDaemon = true }.start()
    }

    private fun pump() {
        try {
            while (true) {
                val m = ws.read() ?: break
                if (m.binary) {
                    if (m.data.isNotEmpty()) queue.put(m.data)
                    continue
                }
                when (val msg = JobProtocol.message(m.data.toString(Charsets.UTF_8))) {
                    is JobMessage.Started -> {
                        started = msg
                        onStarted(msg)
                    }
                    is JobMessage.Exit -> exitCode = msg.code
                    is JobMessage.Failed -> error = msg.message
                    else -> Unit
                }
            }
        } catch (_: IOException) {
        }
        queue.put(endMark)
        tellEnd()
    }

    private fun tellEnd() {
        synchronized(finished) {
            if (told) return
            told = true
        }
        onExit(exitCode, error)
    }

    /** Lets go of the program: the server ends it when the connection ends. */
    override fun close() {
        if (closed) return
        closed = true
        runCatching { ws.sendText("{\"type\":\"close\"}") }
        runCatching { ws.close() }
    }

    fun awaitEnd(ms: Long): Boolean {
        val deadline = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < deadline) {
            synchronized(finished) { if (told) return true }
            Thread.sleep(10)
        }
        return synchronized(finished) { told }
    }
}

/** What the app asks of the terminal server about jobs; [JobClient] is the real one, tests use a fake. */
interface JobApi {
    fun openStream(spec: JobSpec): JobPipe
    fun run(spec: JobSpec): String
    fun list(): List<JobRow>
    fun stop(id: String, force: Boolean): Boolean
    fun log(id: String, offset: Long = 0, max: Int = 1 shl 20): String?
}

/** Talks to the terminal server about jobs. [endpoint] is where the server is now (null when it is not running). */
class JobClient(
    private val endpoint: () -> Endpoint?,
    private val http: (port: Int, method: String, path: String, token: String, body: String, timeoutMs: Int) -> LocalHttp.Response =
        { port, method, path, token, body, timeoutMs -> LocalHttp.request(port, method, path, token, body, timeoutMs) },
    private val connect: (Endpoint) -> WebSocket = { WebSocket.connect(it.port, JobProtocol.socketPath(it.token)) },
) : JobApi {
    class NoServer : IOException("The terminal server is not running")

    private fun at(): Endpoint = endpoint() ?: throw NoServer()

    /** Starts a program with pipes for its input and output (a language server). The first message tells the server what to run. */
    override fun openStream(spec: JobSpec): JobPipe {
        val ws = connect(at())
        try {
            ws.sendText(spec.toJson())
        } catch (e: IOException) {
            runCatching { ws.close() }
            throw e
        }
        return JobPipe(ws).also { it.start() }
    }

    /** Starts a program that has no pipes (an install); what it prints goes to its log. Returns the id to ask about it. */
    override fun run(spec: JobSpec): String {
        val e = at()
        val r = http(e.port, "POST", "/jobs/run", e.token, spec.toJson(), 5000)
        if (r.status != 200) throw IOException(r.body.trim().ifEmpty { "The server answered ${r.status}" })
        return ((runCatching { Json.parse(r.body.trim()) }.getOrNull() as? Map<*, *>)?.get("id") as? String)
            ?: throw IOException("Unreadable answer")
    }

    override fun list(): List<JobRow> {
        val e = at()
        val r = http(e.port, "GET", "/jobs", e.token, "", 3000)
        if (r.status != 200) throw IOException("The server answered ${r.status}")
        return JobProtocol.rows(r.body) ?: throw IOException("Unreadable answer")
    }

    /** True when the server found the process and signalled it (graceful, or with [force] at once). */
    override fun stop(id: String, force: Boolean): Boolean {
        val e = at()
        val r = http(e.port, "POST", JobProtocol.stopPath(id, force), e.token, "", 3000)
        if (r.status != 200) throw IOException(r.body.trim().ifEmpty { "The server answered ${r.status}" })
        return JobProtocol.stopFound(r.body)
    }

    /** A part of a job's log from [offset] (the whole log when it is small); null when there is none. */
    override fun log(id: String, offset: Long, max: Int): String? {
        val e = at()
        val r = http(e.port, "GET", JobProtocol.logPath(id, offset, max), e.token, "", 5000)
        return if (r.status == 200) r.body else null
    }
}
