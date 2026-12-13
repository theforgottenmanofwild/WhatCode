package com.whatcode.background

import com.whatcode.settings.ValueStore

/**
 * Remembers what was running the last time the app was seen alive, so the next start can tell that the process was
 * stopped and say what was lost. The record is erased whenever nothing is running, which is how a normal end is told
 * from a stop. State, not a setting: it is not part of an export. No Android here (unit tested).
 */
class BackgroundState(private val store: ValueStore) {

    private fun int(key: String) = store.get(key) as? Int ?: 0
    private fun text(key: String) = store.get(key) as? String

    /** What was running at the last record, or null when nothing was. */
    fun expected(): Expected? {
        val load = Load(int("terminals"), int("busy"), int("servers"), int("jobs"), int("tasks"))
        if (load.isEmpty) return null
        val dir = text("run_dir")
        val command = text("run_cmd")
        return Expected(load, text("at")?.toLongOrNull() ?: 0L, if (dir != null && command != null) RunCommand(dir, command) else null)
    }

    /** Writes down [load]; an empty one erases the record. */
    fun record(load: Load, nowMs: Long) {
        if (load.isEmpty) {
            clear()
            return
        }
        store.put("terminals", load.terminals)
        store.put("busy", load.busyTerminals)
        store.put("servers", load.servers)
        store.put("jobs", load.jobs)
        store.put("tasks", load.tasks)
        store.put("at", nowMs.toString())
    }

    /** Forgets what was running (it ended, or the message about it was answered). The last Run command is kept. */
    fun clear() {
        for (key in listOf("terminals", "busy", "servers", "jobs", "tasks", "at")) store.put(key, null)
    }

    /** The command Run started last, for a restart. */
    fun noteRun(run: RunCommand) {
        store.put("run_dir", run.dir)
        store.put("run_cmd", run.command)
    }
}
