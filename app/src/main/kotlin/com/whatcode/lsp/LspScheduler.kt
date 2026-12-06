package com.whatcode.lsp

/**
 * Decides which language servers run. Nothing runs because it is switched on: a server starts when a file of one of its
 * languages is shown and its project root is found, one process for each (server, root) shared by all its files. At
 * most [Limits.max] run at once: when the limit is reached the least recently used server with no open files is
 * stopped, and when every one is in use the new one waits in a queue. A server stops when its last file has been closed
 * for [Limits.idleMs], when it is switched off, or when it does not start in time; a crash is answered with a few
 * restarts and then a plain error. No Android here (unit tested with a fake launcher and a fake clock).
 */
class LspScheduler(
    private val servers: () -> List<ServerSpec>,
    private val enabled: (String) -> Boolean,
    private val roots: LspRoots,
    private val launcher: Launcher,
    private val limits: () -> Limits,
    private val startTimeoutMs: (String) -> Long,
    private val now: () -> Long,
    /** Whether a server that can work on a lone file starts for one that is in no project. */
    private val loose: () -> Boolean = { true },
) {
    /** [max] servers at once; [idleMs] the time a server with no files is kept (0 stops it at once, -1 never); [lazy] false keeps servers until they are switched off or pushed out. */
    class Limits(val max: Int, val idleMs: Long, val lazy: Boolean)

    data class Key(val serverId: String, val root: String)

    enum class Phase { QUEUED, STARTING, RUNNING, STOPPED, FAILED }

    class Status(val key: Key, val name: String, val phase: Phase, val message: String?, val files: Int)

    interface Handle {
        /** Ends the server, and everything it started. Must not block. */
        fun stop()
    }

    interface Callbacks {
        /** The server finished its handshake. */
        fun ready()

        /** The server ended; [reason] says why when it was not asked to. */
        fun exited(reason: String?)
    }

    interface Launcher {
        /** Starts the server for [key] and returns at once; progress comes back through [callbacks]. */
        fun start(key: Key, spec: ServerSpec, callbacks: Callbacks): Handle
    }

    @Volatile var onChange: () -> Unit = {}

    private class Instance(val key: Key, val spec: ServerSpec) {
        val files = LinkedHashSet<String>()
        var phase = Phase.STOPPED
        var message: String? = null
        var handle: Handle? = null
        var generation = 0
        var lastUsed = 0L
        var startedAt = 0L
        var queuedAt = 0L
        /** Stopped by the person: showing a file again does not start it until they ask or its files were all closed. */
        var held = false
        val crashes = ArrayList<Long>()
    }

    private val lock = Any()
    private val instances = LinkedHashMap<Key, Instance>()
    private val fileKeys = HashMap<String, MutableSet<Key>>()
    private var queueCounter = 0L
    private var dirty = false

    private fun <T> locked(block: () -> T): T {
        val result = synchronized(lock) { block() }
        val fire = synchronized(lock) { dirty.also { dirty = false } }
        if (fire) onChange()
        return result
    }

    // ------------------------------------------------------------------ files

    /** A file is on screen: every enabled server of its language that finds a root for it is wanted. Returns the keys that serve it. */
    fun fileShown(uri: String, path: String, language: String): List<Key> = locked {
        val keys = ArrayList<Key>()
        for (spec in servers()) {
            if (language !in spec.languages || !enabled(spec.id)) continue
            val root = roots.rootFor(path, spec.rootMarkers)
                ?: (if (spec.looseFiles && loose()) roots.rootFor(path, emptyList()) else null)
                ?: continue
            val key = Key(spec.id, root)
            val inst = instances.getOrPut(key) { Instance(key, spec) }
            inst.files.add(uri)
            inst.lastUsed = now()
            fileKeys.getOrPut(uri) { HashSet() }.add(key)
            keys.add(key)
            if (inst.phase == Phase.STOPPED && !inst.held) request(inst)
            dirty = true
        }
        keys
    }

    /** A file is no longer open. */
    fun fileClosed(uri: String) = locked {
        val keys = fileKeys.remove(uri) ?: return@locked
        for (k in keys) {
            val inst = instances[k] ?: continue
            inst.files.remove(uri)
            inst.lastUsed = now()
            if (inst.files.isEmpty()) afterLastFile(inst)
        }
        drain()
        dirty = true
    }

    private fun afterLastFile(inst: Instance) {
        inst.held = false
        when {
            inst.phase == Phase.QUEUED -> inst.phase = Phase.STOPPED
            inst.phase == Phase.FAILED -> instances.remove(inst.key)
            limits().lazy && limits().idleMs == 0L && active(inst) -> stop(inst)
        }
    }

    // ------------------------------------------------------------------ the pool

    private fun active(i: Instance) = i.phase == Phase.STARTING || i.phase == Phase.RUNNING

    private fun activeCount() = instances.values.count { active(it) }

    /** A server is wanted: it starts when there is room, pushes out the least recently used one with no files, or waits. */
    private fun request(inst: Instance) {
        val max = limits().max.coerceAtLeast(1)
        if (activeCount() >= max) evictOne(except = inst)
        if (activeCount() < max) launch(inst) else {
            inst.phase = Phase.QUEUED
            inst.message = "Waiting: $max servers are running."
            inst.queuedAt = ++queueCounter
        }
    }

    /** Stops the least recently used active server that has no open files. Returns false when every one is in use. */
    private fun evictOne(except: Instance?): Boolean {
        val victim = instances.values.filter { it !== except && active(it) && it.files.isEmpty() }.minByOrNull { it.lastUsed } ?: return false
        stop(victim)
        return true
    }

    private fun launch(inst: Instance) {
        inst.generation++
        val gen = inst.generation
        inst.phase = Phase.STARTING
        inst.message = null
        inst.startedAt = now()
        val handle = launcher.start(inst.key, inst.spec, object : Callbacks {
            override fun ready() = locked {
                if (inst.generation == gen && inst.phase == Phase.STARTING) {
                    inst.phase = Phase.RUNNING
                    dirty = true
                }
            }

            override fun exited(reason: String?) = locked { crashed(inst, gen, reason) }
        })
        // The server may already have reported back (ended at once): then this handle belongs to a past start.
        if (inst.generation == gen) inst.handle = handle else handle.stop()
    }

    private fun crashed(inst: Instance, gen: Int, reason: String?) {
        if (inst.generation != gen || !active(inst)) return
        inst.handle = null
        val t = now()
        inst.crashes.removeAll { t - it > CRASH_WINDOW_MS }
        inst.crashes.add(t)
        dirty = true
        when {
            inst.files.isEmpty() -> inst.phase = Phase.STOPPED
            inst.crashes.size > MAX_RESTARTS -> {
                inst.phase = Phase.FAILED
                inst.message = (reason ?: "The server stopped.") + " It was started ${inst.crashes.size} times in a row; tap Try again."
            }
            else -> launch(inst)
        }
        drain()
    }

    private fun stop(inst: Instance) {
        val h = inst.handle
        inst.generation++
        inst.handle = null
        inst.phase = Phase.STOPPED
        inst.message = null
        dirty = true
        h?.stop()
    }

    /** Starts waiting servers, in the order they asked, while there is room. */
    private fun drain() {
        val max = limits().max.coerceAtLeast(1)
        while (true) {
            val next = instances.values.filter { it.phase == Phase.QUEUED }.minByOrNull { it.queuedAt } ?: return
            if (activeCount() >= max && !evictOne(except = next)) return
            if (activeCount() >= max) return
            launch(next)
            dirty = true
        }
    }

    // ------------------------------------------------------------------ time and settings

    /** Called now and then: stops servers that have been idle too long or did not start in time. */
    fun tick() = locked {
        val l = limits()
        val t = now()
        for (inst in instances.values.toList()) {
            if (inst.phase == Phase.STARTING && t - inst.startedAt >= startTimeoutMs(inst.key.serverId)) {
                val h = inst.handle
                inst.generation++
                inst.handle = null
                inst.phase = Phase.FAILED
                inst.message = "It did not start in ${startTimeoutMs(inst.key.serverId) / 1000} seconds."
                dirty = true
                h?.stop()
            } else if (active(inst) && inst.files.isEmpty() && l.lazy && l.idleMs > 0 && t - inst.lastUsed >= l.idleMs) {
                stop(inst)
            }
        }
        drain()
    }

    /** The settings changed: servers that are switched off stop, and servers beyond a lowered limit that are not in use are pushed out. */
    fun settingsChanged() = locked {
        for (inst in instances.values.toList()) {
            if (!enabled(inst.key.serverId)) {
                if (active(inst)) stop(inst)
                inst.files.clear()
                instances.remove(inst.key)
                dirty = true
            }
        }
        val max = limits().max.coerceAtLeast(1)
        while (activeCount() > max && evictOne(except = null)) { /* one at a time */ }
        drain()
        dirty = true
    }

    /** Tries a failed or stopped server again. */
    fun retry(key: Key) = locked {
        val inst = instances[key] ?: return@locked
        if (inst.phase == Phase.FAILED || inst.phase == Phase.STOPPED) {
            inst.crashes.clear()
            inst.held = false
            request(inst)
            dirty = true
        }
    }

    /** Stops one server on purpose (the Processes page). It is started again by [retry], or when a file of it is shown after all were closed. */
    fun stopServer(key: Key) = locked {
        val inst = instances[key] ?: return@locked
        if (active(inst) || inst.phase == Phase.QUEUED) stop(inst)
        inst.held = true
        drain()
    }

    /** Ends everything (the screen is going away). */
    fun shutdown() = locked {
        for (inst in instances.values) if (active(inst)) stop(inst)
        instances.clear()
        fileKeys.clear()
        dirty = true
    }

    // ------------------------------------------------------------------ what is going on

    fun statuses(): List<Status> = synchronized(lock) {
        instances.values.map { Status(it.key, it.spec.name, it.phase, it.message, it.files.size) }
    }

    /** The servers that serve [uri], in the order their answers are preferred. */
    fun serversFor(uri: String): List<Status> = synchronized(lock) {
        (fileKeys[uri] ?: emptySet<Key>()).mapNotNull { instances[it] }
            .sortedBy { it.spec.priority }
            .map { Status(it.key, it.spec.name, it.phase, it.message, it.files.size) }
    }

    private companion object {
        const val MAX_RESTARTS = 3
        const val CRASH_WINDOW_MS = 60_000L
    }
}
