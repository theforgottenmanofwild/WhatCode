package com.whatcode.debug

/** One level of the call stack; [path] is null for code that has no file. Lines count from 1. */
data class DapFrame(val id: Int, val name: String, val path: String?, val line: Int)

data class DapScope(val name: String, val reference: Int, val expensive: Boolean)

/** A variable or the result of a watch; [reference] is above 0 when it has parts to open. */
data class DapVariable(val name: String, val value: String, val type: String, val reference: Int)

/**
 * A debugging session: it starts the program, sends the breakpoints and follows where the program stands. Some adapters
 * (the one for Node) ask for a further connection for each program they start; those are kept here too. Safe to use
 * from any thread; [Listener] is told on whichever thread the news arrived. No Android here (unit tested).
 */
class DapSession(
    private val connect: () -> DapConnection,
    private val configuration: Map<String, Any?>,
    private val breakpoints: () -> Map<String, List<Int>>,
    private val listener: Listener,
    /** The exception filters asked of the debugger; empty to stop on none. */
    private val exceptionFilters: List<String> = listOf("uncaught"),
    private val stackDepth: Int = 50,
) {
    enum class Status { STARTING, RUNNING, STOPPED, ENDED }

    interface Listener {
        fun changed()
        fun output(text: String)
    }

    private class Target(val connection: DapConnection) {
        var configured = false
    }

    private val lock = Any()
    private val targets = ArrayList<Target>()
    private var active: Target? = null
    private var thread = 0
    private var generation = 0

    @Volatile var status = Status.STARTING
        private set

    /** Why the program is stopped (`breakpoint`, `step`, `exception`...). */
    @Volatile var reason = ""
        private set
    @Volatile var frames: List<DapFrame> = emptyList()
        private set
    @Volatile var frameIndex = 0
        private set

    /** Why the session could not go on, or null. */
    @Volatile var failure: String? = null
        private set

    val frame: DapFrame? get() = frames.getOrNull(frameIndex)

    /** Starts the program. Blocks while connecting, so never call it on the main thread. */
    fun start() = open("launch", configuration)

    private fun open(request: String, config: Map<String, Any?>) {
        val connection = connect()
        val target = Target(connection)
        synchronized(lock) {
            if (status == Status.ENDED) {
                connection.close()
                return
            }
            targets.add(target)
        }
        connection.onEvent = { name, body -> event(target, name, body) }
        connection.onRequest = { name, arguments -> adapterRequest(name, arguments) }
        connection.onClosed = { gone(target) }
        connection.start()
        val hello = mapOf(
            "clientID" to "whatcode", "adapterID" to "whatcode", "linesStartAt1" to true, "columnsStartAt1" to true,
            "pathFormat" to "path", "supportsStartDebuggingRequest" to true,
        )
        connection.request("initialize", hello) { reply ->
            if (!reply.ok) {
                fail(reply.message)
            } else {
                // The answer to this comes only once the program is set up, after the `initialized` event.
                connection.request(request, config) { if (!it.ok) fail(it.message) }
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun adapterRequest(name: String, arguments: Map<*, *>): Boolean {
        if (name != "startDebugging") return false
        val config = arguments["configuration"] as? Map<String, Any?> ?: return false
        return try {
            open(arguments["request"] as? String ?: "launch", config)
            true
        } catch (e: Exception) {
            fail(e.message ?: "The program could not be debugged.")
            false
        }
    }

    private fun event(target: Target, name: String, body: Map<*, *>) {
        when (name) {
            "initialized" -> configure(target)
            "stopped" -> stopped(target, body)
            "continued" -> {
                val was = synchronized(lock) {
                    if (target !== active || status != Status.STOPPED) return
                    running()
                }
                if (was) listener.changed()
            }
            "output" -> {
                val text = body["output"] as? String ?: return
                if (body["category"] != "telemetry") listener.output(text)
            }
            "exited" -> (body["exitCode"] as? Number)?.let { listener.output("The program ended with code ${it.toInt()}.\n") }
            "terminated" -> gone(target)
        }
    }

    private fun configure(target: Target) {
        synchronized(lock) {
            if (target.configured) return
            target.configured = true
        }
        for ((path, lines) in breakpoints()) send(target, path, lines)
        target.connection.request("setExceptionBreakpoints", mapOf("filters" to exceptionFilters))
        target.connection.request("configurationDone")
        synchronized(lock) { if (status == Status.STARTING) status = Status.RUNNING }
        listener.changed()
    }

    private fun send(target: Target, path: String, lines: List<Int>) {
        target.connection.request(
            "setBreakpoints",
            mapOf("source" to mapOf("path" to path), "breakpoints" to lines.map { mapOf("line" to it) }),
        )
    }

    private fun stopped(target: Target, body: Map<*, *>) {
        val asked: Int
        val id: Int
        synchronized(lock) {
            if (status == Status.ENDED) return
            active = target
            thread = (body["threadId"] as? Number)?.toInt() ?: thread
            status = Status.STOPPED
            reason = body["reason"] as? String ?: ""
            frames = emptyList()
            frameIndex = 0
            asked = ++generation
            id = thread
        }
        listener.changed()
        target.connection.request("stackTrace", mapOf("threadId" to id, "startFrame" to 0, "levels" to stackDepth)) { reply ->
            val read = list(reply.body, "stackFrames").map { f ->
                DapFrame(
                    int(f["id"]), f["name"] as? String ?: "?",
                    (f["source"] as? Map<*, *>)?.get("path") as? String, int(f["line"]),
                )
            }
            synchronized(lock) {
                if (asked != generation) return@request
                frames = read
            }
            listener.changed()
        }
    }

    /** Call with the lock held. */
    private fun running(): Boolean {
        status = Status.RUNNING
        frames = emptyList()
        frameIndex = 0
        generation++
        return true
    }

    fun resume() = move("continue")
    fun stepOver() = move("next")
    fun stepInto() = move("stepIn")
    fun stepOut() = move("stepOut")

    private fun move(command: String) {
        val target: Target
        val id: Int
        synchronized(lock) {
            if (status != Status.STOPPED) return
            target = active ?: return
            id = thread
            running()
        }
        listener.changed()
        target.connection.request(command, mapOf("threadId" to id))
    }

    fun pause() {
        val target = synchronized(lock) { if (status == Status.RUNNING) targets.lastOrNull() else null } ?: return
        target.connection.request("threads") { reply ->
            val first = list(reply.body, "threads").firstOrNull() ?: return@request
            target.connection.request("pause", mapOf("threadId" to int(first["id"])))
        }
    }

    fun selectFrame(index: Int) {
        synchronized(lock) {
            if (index !in frames.indices) return
            frameIndex = index
        }
        listener.changed()
    }

    fun scopes(done: (List<DapScope>) -> Unit) {
        val target = stoppedTarget() ?: return done(emptyList())
        val at = frame ?: return done(emptyList())
        target.connection.request("scopes", mapOf("frameId" to at.id)) { reply ->
            done(list(reply.body, "scopes").map { DapScope(it["name"] as? String ?: "", int(it["variablesReference"]), it["expensive"] == true) })
        }
    }

    fun variables(reference: Int, done: (List<DapVariable>) -> Unit) {
        val target = stoppedTarget() ?: return done(emptyList())
        target.connection.request("variables", mapOf("variablesReference" to reference)) { reply ->
            done(
                list(reply.body, "variables").map {
                    DapVariable(it["name"] as? String ?: "", it["value"] as? String ?: "", it["type"] as? String ?: "", int(it["variablesReference"]))
                },
            )
        }
    }

    /** Works out [expression] in the chosen frame; a failure is given back as the value. */
    fun evaluate(expression: String, done: (DapVariable) -> Unit) {
        val target = stoppedTarget()
        val at = frame
        if (target == null || at == null) return done(DapVariable(expression, "not stopped", "", 0))
        val arguments = mapOf("expression" to expression, "frameId" to at.id, "context" to "watch")
        target.connection.request("evaluate", arguments) { reply ->
            done(
                if (reply.ok) DapVariable(expression, reply.body["result"] as? String ?: "", reply.body["type"] as? String ?: "", int(reply.body["variablesReference"]))
                else DapVariable(expression, reply.message, "", 0),
            )
        }
    }

    /** Sends the breakpoints of one file again, after they changed. */
    fun breakpointsChanged(path: String, lines: List<Int>) {
        val ready = synchronized(lock) { targets.filter { it.configured } }
        for (t in ready) send(t, path, lines)
    }

    /** Ends the program and the session. */
    fun stop() {
        val first = synchronized(lock) { targets.firstOrNull() }
        first?.connection?.request("disconnect", mapOf("terminateDebuggee" to true))
        end()
    }

    private fun stoppedTarget(): Target? = synchronized(lock) { if (status == Status.STOPPED) active else null }

    /** A program ended or its connection closed: the first one's end is the session's. */
    private fun gone(target: Target) {
        val first = synchronized(lock) {
            if (target !in targets) return
            if (targets.first() === target) true else {
                targets.remove(target)
                if (active === target) {
                    active = null
                    running()
                }
                false
            }
        }
        if (first) end() else {
            target.connection.close()
            listener.changed()
        }
    }

    private fun fail(message: String) {
        synchronized(lock) {
            if (status == Status.ENDED) return
            failure = message
        }
        end()
    }

    private fun end() {
        val open = synchronized(lock) {
            if (status == Status.ENDED) return
            running()
            status = Status.ENDED
            active = null
            ArrayList(targets).also { targets.clear() }
        }
        for (t in open) t.connection.close()
        listener.changed()
    }

    private fun int(v: Any?): Int = (v as? Number)?.toInt() ?: 0

    private fun list(body: Map<*, *>, key: String): List<Map<*, *>> = (body[key] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
}
