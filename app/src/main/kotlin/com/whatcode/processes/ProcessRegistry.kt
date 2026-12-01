package com.whatcode.processes

/** The kinds of process the app starts or owns, as the Processes page groups them. */
enum class Kind(val label: String) {
    LANGUAGE_SERVER("Language servers"),
    INSTALL("Installs"),
    TERMINAL("Terminal sessions"),
    TERMINAL_SERVER("Terminal server"),
    PREVIEW("Preview server"),
    JOB("Git and build jobs"),
    OTHER("Other"),
}

enum class Status { STARTING, RUNNING, STOPPING, STOPPED, FAILED }

/** A process told apart from any other that gets its number later: the number and the moment it started (clock ticks since boot). */
data class Identity(val pid: Int, val startTicks: Long)

/** One row of the Processes page. */
data class ProcessInfo(
    val id: String,
    val kind: Kind,
    val name: String,
    /** What it belongs to: a project, a file or a server. */
    val belongsTo: String,
    val identity: Identity?,
    val startedAtMs: Long,
    val status: Status,
    val memoryKb: Long? = null,
    val hasLog: Boolean = false,
    /** A terminal session with a command still running in it. */
    val busy: Boolean = false,
    val canRestart: Boolean = false,
    /** The terminal server watches this one: it may belong to another app (Termux), whose /proc this app cannot read. */
    val checkedByServer: Boolean = false,
)

/** What can be done to one process; each owner of a process supplies its own. None of these may block for long. */
interface ProcessController {
    /** Asks the process to end (a graceful stop). */
    fun terminate()

    /** Ends it at once. */
    fun kill()

    fun isAlive(): Boolean

    /** Starts it again; false when that makes no sense for this process. */
    fun restart(): Boolean = false

    /** The text of its log, or null when it has none. */
    fun log(): String? = null
}

/** Reads the facts about a process from /proc (the text of a file, or null when it is not there). No Android here (unit tested). */
class ProcFiles(private val read: (String) -> String?) {

    /** True only when the process with this number still is the one that started at [identity]'s time: a number that was handed to another process later is not. */
    fun same(identity: Identity): Boolean {
        val ticks = startTicks(identity.pid) ?: return false
        return ticks == identity.startTicks
    }

    fun startTicks(pid: Int): Long? = read("/proc/$pid/stat")?.let { parseStartTicks(it) }

    fun identityOf(pid: Int): Identity? = startTicks(pid)?.let { Identity(pid, it) }

    /** Resident memory in kB, when /proc lets the app read it. */
    fun memoryKb(pid: Int): Long? = read("/proc/$pid/status")?.let { parseRssKb(it) }

    companion object {
        /** Field 22 of /proc/<pid>/stat. The name in brackets may hold spaces and brackets, so the line is read from its last `)`. */
        fun parseStartTicks(stat: String): Long? {
            val close = stat.lastIndexOf(')')
            if (close < 0) return null
            val fields = stat.substring(close + 1).trim().split(' ').filter { it.isNotEmpty() }
            return fields.getOrNull(19)?.toLongOrNull()
        }

        fun parseRssKb(status: String): Long? {
            val line = status.lineSequence().firstOrNull { it.startsWith("VmRSS:") } ?: return null
            return line.removePrefix("VmRSS:").trim().split(' ').firstOrNull()?.toLongOrNull()
        }
    }
}

enum class StopResult {
    /** It ended after the polite request. */
    STOPPED,

    /** It did not end in time and was ended by force. */
    FORCED,

    /** It was already gone, or its number now belongs to another process: nothing was signalled. */
    GONE,

    /** The app did not start it, so it is not managed here. */
    NOT_MANAGED,
}

/**
 * The one list of everything the app runs. Owners in the app register their processes with a controller; the Go
 * terminal server's own list is merged in. Only what is in the list can be stopped, and before anything is signalled
 * the process is checked to still be the one that was registered. No Android here (unit tested).
 */
class ProcessRegistry(
    private val proc: ProcFiles,
    private val now: () -> Long = System::currentTimeMillis,
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
) {
    private class Entry(val info: () -> ProcessInfo, val controller: ProcessController)

    /** Processes the Go server runs: their rows, and the way to act on one. */
    interface Remote {
        fun list(): List<ProcessInfo>
        fun controller(id: String): ProcessController?
    }

    @Volatile var onChange: () -> Unit = {}

    private val lock = Any()
    private val entries = LinkedHashMap<String, Entry>()
    private val stopping = HashSet<String>()
    @Volatile private var remote: Remote? = null

    fun register(id: String, controller: ProcessController, info: () -> ProcessInfo) {
        synchronized(lock) { entries[id] = Entry(info, controller) }
        onChange()
    }

    fun unregister(id: String) {
        synchronized(lock) { entries.remove(id) }
        onChange()
    }

    fun setRemote(r: Remote?) {
        remote = r
    }

    /** Every managed process, once: what the app registered, plus what the Go server reports that the app did not register itself. Memory is read fresh; a process that is gone is shown as stopped. */
    fun snapshot(): List<ProcessInfo> {
        val local = synchronized(lock) { entries.values.map { it.info() } }
        val seen = HashSet<String>()
        val out = ArrayList<ProcessInfo>()
        val remoteById = (runCatching { remote?.list() }.getOrNull() ?: emptyList()).associateBy { it.id }
        for (l in local) {
            seen.add(l.id)
            val r = remoteById[l.id]
            // The app knows what a process is for; the Go server knows its number.
            out.add(refresh(if (r != null && l.identity == null) l.copy(identity = r.identity) else l))
        }
        for (r in remoteById.values) if (seen.add(r.id)) out.add(refresh(r))
        return out
    }

    private fun refresh(info: ProcessInfo): ProcessInfo {
        val stoppingNow = synchronized(lock) { info.id in stopping }
        val identity = info.identity
        var status = if (stoppingNow) Status.STOPPING else info.status
        var memory = info.memoryKb
        if (identity != null && !info.checkedByServer && (status == Status.RUNNING || status == Status.STARTING || status == Status.STOPPING)) {
            if (!proc.same(identity)) status = Status.STOPPED else proc.memoryKb(identity.pid)?.let { memory = it }
        }
        return info.copy(status = status, memoryKb = memory)
    }

    private fun controllerFor(id: String): ProcessController? =
        synchronized(lock) { entries[id]?.controller } ?: remote?.controller(id)

    private fun infoFor(id: String): ProcessInfo? = snapshot().firstOrNull { it.id == id }

    private fun alive(info: ProcessInfo, c: ProcessController): Boolean =
        c.isAlive() && (info.identity == null || info.checkedByServer || proc.same(info.identity))

    /** Stops [id]: asks it to end, waits up to [graceMs], then ends it by force. Blocks; call from a background thread. */
    fun stop(id: String, graceMs: Long = 3_000): StopResult {
        val c = controllerFor(id) ?: return StopResult.NOT_MANAGED
        val info = infoFor(id) ?: return StopResult.NOT_MANAGED
        if (!alive(info, c)) return StopResult.GONE
        synchronized(lock) { stopping.add(id) }
        onChange()
        try {
            c.terminate()
            val end = now() + graceMs
            while (alive(info, c) && now() < end) sleep(POLL_MS)
            if (!alive(info, c)) return StopResult.STOPPED
            c.kill()
            val end2 = now() + KILL_WAIT_MS
            while (alive(info, c) && now() < end2) sleep(POLL_MS)
            return StopResult.FORCED
        } finally {
            synchronized(lock) { stopping.remove(id) }
            onChange()
        }
    }

    /** Ends [id] at once. */
    fun forceStop(id: String): StopResult {
        val c = controllerFor(id) ?: return StopResult.NOT_MANAGED
        val info = infoFor(id) ?: return StopResult.NOT_MANAGED
        if (!alive(info, c)) return StopResult.GONE
        c.kill()
        onChange()
        return StopResult.FORCED
    }

    /** Starts [id] again where that makes sense. */
    fun restart(id: String): Boolean {
        val c = controllerFor(id) ?: return false
        val ok = c.restart()
        onChange()
        return ok
    }

    fun log(id: String): String? = controllerFor(id)?.log()

    /** The order Stop all works in: the terminal server last, because the sessions and jobs it runs end with it. */
    fun stopAllOrder(): List<ProcessInfo> =
        snapshot().filter { it.status == Status.RUNNING || it.status == Status.STARTING }.sortedBy { if (it.kind == Kind.TERMINAL_SERVER) 1 else 0 }

    /** True when stopping [targets] would end a terminal session that still has a command running: the page then asks more strongly. */
    fun needsStrongConfirm(targets: List<ProcessInfo> = stopAllOrder()): Boolean =
        targets.any { (it.kind == Kind.TERMINAL || it.kind == Kind.TERMINAL_SERVER) && (it.busy || it.kind == Kind.TERMINAL_SERVER && snapshot().any { s -> s.kind == Kind.TERMINAL && s.busy }) }

    fun stopAll(graceMs: Long = 3_000): Map<String, StopResult> {
        val out = LinkedHashMap<String, StopResult>()
        for (p in stopAllOrder()) out[p.id] = stop(p.id, graceMs)
        return out
    }

    private companion object {
        const val POLL_MS = 50L
        const val KILL_WAIT_MS = 2_000L
    }
}
