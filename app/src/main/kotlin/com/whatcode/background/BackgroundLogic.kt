package com.whatcode.background

import com.whatcode.processes.Kind
import com.whatcode.processes.ProcessInfo
import com.whatcode.processes.Status

/**
 * What the app is running that is worth keeping alive while the screen is left: terminal sessions, preview servers,
 * jobs of the terminal server (git and builds) and the app's own long tasks (archives, installs).
 */
data class Load(
    val terminals: Int = 0,
    /** Terminal sessions with a command still running in them (a part of [terminals]). */
    val busyTerminals: Int = 0,
    val servers: Int = 0,
    val jobs: Int = 0,
    val tasks: Int = 0,
) {
    val isEmpty: Boolean get() = terminals == 0 && servers == 0 && jobs == 0 && tasks == 0
}

/** The command Run started last, so that a restart can start it again. */
data class RunCommand(val dir: String, val command: String)

/** What was running when the app was last seen alive, and when. */
data class Expected(val load: Load, val atMs: Long, val run: RunCommand?)

/** What a one-tap restart does. */
data class RestartPlan(val reopenTabs: Boolean, val rerun: RunCommand?)

/** Rules for keeping work alive and for the "was stopped" message. No Android here (unit tested). */
object BackgroundLogic {

    /** The id prefixes of what the app starts itself, as [com.whatcode.processes.AppProcesses] numbers them. */
    const val TASK_PREFIX = "task:"
    private const val CHILD_PREFIX = "child:"

    private fun alive(s: Status) = s == Status.RUNNING || s == Status.STARTING

    /** Counts what is running in [list], the rows of the process registry. */
    fun load(list: List<ProcessInfo>): Load {
        var terminals = 0
        var busy = 0
        var servers = 0
        var jobs = 0
        var tasks = 0
        for (p in list) {
            if (!alive(p.status)) continue
            when (p.kind) {
                Kind.TERMINAL -> {
                    terminals++
                    if (p.busy) busy++
                }
                Kind.PREVIEW -> servers++
                Kind.JOB, Kind.INSTALL ->
                    if (p.id.startsWith(TASK_PREFIX) || p.id.startsWith(CHILD_PREFIX)) tasks++ else jobs++
                Kind.LANGUAGE_SERVER, Kind.TERMINAL_SERVER, Kind.OTHER -> Unit
            }
        }
        return Load(terminals, busy, servers, jobs, tasks)
    }

    /** The words of the notification: what is being kept running. */
    fun summary(load: Load): String {
        val parts = ArrayList<String>()
        if (load.terminals > 0) parts.add(count(load.terminals, "terminal session"))
        if (load.servers > 0) parts.add(count(load.servers, "preview server"))
        if (load.jobs + load.tasks > 0) parts.add(count(load.jobs + load.tasks, "job"))
        return when (parts.size) {
            0 -> "Nothing is running"
            1 -> parts[0]
            else -> parts.dropLast(1).joinToString(", ") + " and " + parts.last()
        }
    }

    private fun count(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"

    /**
     * What the process dying took away. A terminal session lives in the terminal server, so it is lost only when that
     * server is gone or holds no session; preview servers and the app's own tasks lived in the app's process and always
     * are; the server's jobs are lost only with the server.
     */
    fun lost(expected: Expected, serverAnswers: Boolean, serverSessions: Int): Load {
        val l = expected.load
        val sessionsKept = serverAnswers && serverSessions > 0
        return Load(
            terminals = if (sessionsKept) 0 else l.terminals,
            busyTerminals = if (sessionsKept) 0 else l.busyTerminals,
            servers = l.servers,
            jobs = if (serverAnswers) 0 else l.jobs,
            tasks = l.tasks,
        )
    }

    /** What the one-tap restart does for [lost]. */
    fun restart(lost: Load, expected: Expected): RestartPlan = RestartPlan(
        reopenTabs = lost.terminals > 0,
        rerun = expected.run?.takeIf { lost.busyTerminals > 0 },
    )

    /** The short message shown when the app is started again after being stopped. */
    fun stoppedMessage(lost: Load): String = "WhatCode was stopped while ${summary(lost)} " +
        (if (lost.terminals + lost.servers + lost.jobs + lost.tasks == 1) "was" else "were") + " running."

    /** What Restart will do, in words. */
    fun restartWords(plan: RestartPlan): String {
        val parts = ArrayList<String>()
        if (plan.reopenTabs) parts.add("opens your terminal tabs again")
        if (plan.rerun != null) parts.add("runs \"${plan.rerun.command.lineSequence().first().take(60)}\" again in ${plan.rerun.dir}")
        return if (parts.isEmpty()) "" else "Restart " + parts.joinToString(" and ") + "."
    }
}
