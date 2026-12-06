package com.whatcode.lsp

import com.whatcode.settings.TerminalSettings

/** Runs installs, updates and removals of language servers one at a time for each environment. No Android here (unit tested with a fake runner). */
class LspInstaller(
    private val state: InstallState,
    private val runner: Runner,
    private val binaryPresent: (ServerDef, TerminalSettings.Backend) -> Boolean = { _, _ -> true },
) {
    enum class Phase { QUEUED, RUNNING, SUCCEEDED, FAILED, CANCELLED }

    class Job(
        val id: Int,
        val def: ServerDef,
        val op: InstallOp,
        val backend: TerminalSettings.Backend,
        val source: InstallSource,
    ) {
        @Volatile var phase = Phase.QUEUED
        @Volatile var stage = "Waiting…"
        @Volatile var fraction: Float? = null
        @Volatile var error: String? = null
        /** Only set by a check job: true when a newer version exists. */
        @Volatile var outdated: Boolean? = null
        @Volatile internal var cancelRequested = false
        internal val progress = InstallProgress()
        internal var handle: Handle? = null
        private val log = StringBuilder()

        internal fun append(text: String) = synchronized(log) { if (log.length < LOG_CAP) log.append(text) }

        /** The whole output so far (capped), for "Copy log". */
        fun logText(): String = synchronized(log) { log.toString() }

        val finished: Boolean get() = phase == Phase.SUCCEEDED || phase == Phase.FAILED || phase == Phase.CANCELLED

        private companion object {
            const val LOG_CAP = 512 * 1024
        }
    }

    interface Handle {
        /** Ends the script and everything it started. Must not block. */
        fun stop()
    }

    interface Sink {
        fun output(text: String)

        /** The script ended; null when it was ended by a stop or the server went away. */
        fun exited(code: Int?)

        /** The script could not be started, or contact with it was lost: [message] is shown as the reason. */
        fun failed(message: String) = exited(null)
    }

    interface Runner {
        /** Starts [script] in the environment of [job] and returns at once. */
        fun start(job: Job, script: String, sink: Sink): Handle
    }

    @Volatile var onChange: () -> Unit = {}

    private val lock = Any()
    private val jobs = ArrayList<Job>()
    private var nextId = 1

    /** A snapshot of every job, in the order they were asked for. */
    fun jobs(): List<Job> = synchronized(lock) { ArrayList(jobs) }

    fun jobFor(serverId: String, backend: TerminalSettings.Backend): Job? =
        synchronized(lock) { jobs.lastOrNull { it.def.id == serverId && it.backend == backend && it.op != InstallOp.CHECK } }

    /** True while an install, update or removal of [serverId] is queued or running in [backend]. */
    fun busy(serverId: String, backend: TerminalSettings.Backend): Boolean =
        synchronized(lock) { jobs.any { it.def.id == serverId && it.backend == backend && !it.finished && it.op != InstallOp.CHECK } }

    /**
     * Asks for [op] on [def]. Returns the job, or null when the server has no source for this backend. The same
     * operation already waiting or running is returned instead of a second one.
     */
    fun enqueue(def: ServerDef, op: InstallOp, backend: TerminalSettings.Backend): Job? {
        val source = def.sourcesFor(backend).firstOrNull() ?: return null
        val job: Job
        synchronized(lock) {
            val same = jobs.firstOrNull { it.def.id == def.id && it.backend == backend && it.op == op && !it.finished }
            if (same != null) return same
            if (jobs.size > KEEP) jobs.removeAll { it.finished }
            job = Job(nextId++, def, op, backend, source)
            jobs.add(job)
        }
        pump(backend)
        onChange()
        return job
    }

    /** Stops a queued or running job. A cancelled install or update leaves no "installed" record. */
    fun cancel(job: Job) {
        var handle: Handle? = null
        var wasQueued = false
        synchronized(lock) {
            when (job.phase) {
                Phase.QUEUED -> { job.phase = Phase.CANCELLED; job.stage = "Cancelled"; wasQueued = true }
                Phase.RUNNING -> { job.cancelRequested = true; handle = job.handle }
                else -> {}
            }
        }
        if (wasQueued) { cleanAfter(job); onChange(); return }
        handle?.stop()
    }

    /** Forgets installs that were running when the app died. Returns the ids. */
    fun recover(): List<String> =
        TerminalSettings.Backend.values().flatMap { state.forBackend(it).recover(LspCatalog.all.map { d -> d.id }) }

    private fun pump(backend: TerminalSettings.Backend) {
        val next: Job
        synchronized(lock) {
            if (jobs.any { it.backend == backend && it.phase == Phase.RUNNING }) return
            next = jobs.firstOrNull { it.backend == backend && it.phase == Phase.QUEUED } ?: return
            next.phase = Phase.RUNNING
            next.stage = if (next.op == InstallOp.CHECK) "Checking…" else next.progress.stage
        }
        if (next.op == InstallOp.INSTALL || next.op == InstallOp.UPDATE) state.forBackend(next.backend).markInstalling(next.def.id)
        val script = InstallScripts.script(next.def, next.source, next.op, next.backend)
        val sink = object : Sink {
            override fun output(text: String) {
                next.append(text)
                next.progress.feed(text)
                next.stage = next.progress.stage
                next.fraction = next.progress.fraction
                onChange()
            }

            override fun exited(code: Int?) = finish(next, code, null)

            override fun failed(message: String) = finish(next, null, message)
        }
        try {
            val h = runner.start(next, script, sink)
            synchronized(lock) { if (!next.finished) next.handle = h }
        } catch (e: Exception) {
            finish(next, null, e.message ?: "Could not start")
        }
    }

    private fun finish(job: Job, code: Int?, startError: String?) {
        synchronized(lock) {
            if (job.finished) return
            job.progress.finish()
            val p = job.progress
            if (job.cancelRequested) {
                job.phase = Phase.CANCELLED; job.stage = "Cancelled"
            } else if (startError == null && code == 0 && p.done && p.failCode == null) {
                job.phase = Phase.SUCCEEDED; job.stage = "Done"; job.fraction = 1f
            } else {
                job.phase = Phase.FAILED; job.stage = "Failed"
                job.error = startError ?: InstallErrors.explain(p.failCode, job.logText(), code)
            }
            job.handle = null
        }
        if (job.phase == Phase.SUCCEEDED) succeeded(job) else cleanAfter(job)
        pump(job.backend)
        onChange()
    }

    private fun succeeded(job: Job) {
        val id = job.def.id
        when (job.op) {
            InstallOp.INSTALL, InstallOp.UPDATE ->
                if (binaryPresent(job.def, job.backend)) {
                    state.forBackend(job.backend).markInstalled(id)
                } else {
                    job.phase = Phase.FAILED; job.stage = "Failed"
                    job.error = InstallErrors.explain("missing-binary", "", 0)
                    state.forBackend(job.backend).clear(id)
                }
            InstallOp.UNINSTALL -> state.forBackend(job.backend).clear(id)
            InstallOp.CHECK -> { job.outdated = job.progress.outdated; job.progress.outdated?.let { state.forBackend(job.backend).setOutdated(id, it) } }
        }
    }

    /** After a job that did not succeed: a half done install or update is not an install. */
    private fun cleanAfter(job: Job) {
        if (job.op == InstallOp.INSTALL || job.op == InstallOp.UPDATE) state.forBackend(job.backend).clear(job.def.id)
    }

    private companion object {
        const val KEEP = 50
    }
}
