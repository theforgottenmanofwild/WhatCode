package com.whatcode.processes

/** The words the Processes page writes for a row. No Android here (unit tested). */
object ProcessText {

    fun running(sinceMs: Long, nowMs: Long): String {
        val s = ((nowMs - sinceMs) / 1000).coerceAtLeast(0)
        return when {
            s < 60 -> "$s s"
            s < 3600 -> "${s / 60} min ${s % 60} s"
            else -> "${s / 3600} h ${s % 3600 / 60} min"
        }
    }

    fun memory(kb: Long?): String = when {
        kb == null -> "memory unknown"
        kb < 1024 -> "$kb kB"
        else -> "${(kb + 512) / 1024} MB"
    }

    /** The lines under the name of [p]. */
    fun details(p: ProcessInfo, nowMs: Long): String {
        val live = p.status == Status.RUNNING || p.status == Status.STARTING || p.status == Status.STOPPING
        val first = p.status.name.lowercase().replaceFirstChar { it.uppercase() } +
            if (p.busy && live) " \u00B7 a command is running" else ""
        val facts = ArrayList<String>()
        if (live) {
            facts.add(running(p.startedAtMs, nowMs))
            facts.add(memory(p.memoryKb))
        }
        facts.add(p.identity?.let { "PID ${it.pid}" } ?: "inside the app")
        return listOf(p.belongsTo, first, facts.joinToString(" \u00B7 ")).filter { it.isNotEmpty() }.joinToString("\n")
    }
}
