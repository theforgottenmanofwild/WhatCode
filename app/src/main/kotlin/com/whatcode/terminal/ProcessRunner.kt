package com.whatcode.terminal

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Runs a program as a child of the app and collects what it prints, stopping it when it takes too long. */
class ProcessRunner(
    /** Told about each program while it runs; what it returns is called when the program has ended. */
    private val onStart: (argv: List<String>, process: Process) -> (() -> Unit) = { _, _ -> {} },
) : CommandRunner {

    override fun run(argv: List<String>, env: Map<String, String>, timeoutMs: Long): CommandRunner.Outcome {
        val started = System.currentTimeMillis()
        val builder = ProcessBuilder(argv).redirectErrorStream(true)
        builder.environment().clear()
        builder.environment().putAll(env)
        val process = try {
            builder.start()
        } catch (e: IOException) {
            return CommandRunner.Outcome(null, "", System.currentTimeMillis() - started, "could not start: ${e.message}")
        }
        val ended = onStart(argv, process)
        val out = ByteArrayOutputStream()
        val reader = Thread {
            val buf = ByteArray(8192)
            try {
                while (true) {
                    val n = process.inputStream.read(buf)
                    if (n < 0) break
                    synchronized(out) { if (out.size() < MAX_OUTPUT) out.write(buf, 0, n) }
                }
            } catch (_: IOException) {
            }
        }.apply { isDaemon = true; start() }
        val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!finished) {
            process.destroy()
            if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly()
        }
        reader.join(1_000)
        ended()
        val text = synchronized(out) { out.toString(Charsets.UTF_8.name()) }
        val millis = System.currentTimeMillis() - started
        return if (finished) CommandRunner.Outcome(process.exitValue(), text, millis) else CommandRunner.Outcome(null, text, millis)
    }

    private companion object {
        const val MAX_OUTPUT = 64 * 1024
    }
}
