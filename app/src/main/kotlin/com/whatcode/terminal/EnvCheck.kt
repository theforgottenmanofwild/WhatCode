package com.whatcode.terminal

import java.io.File

/** Runs a program and says how it ended: [exit] is null when it could not be started or did not finish in time. */
interface CommandRunner {
    class Outcome(val exit: Int?, val output: String, val millis: Long, val problem: String? = null) {
        val ok: Boolean get() = exit == 0
    }

    fun run(argv: List<String>, env: Map<String, String>, timeoutMs: Long): Outcome
}

/**
 * The questions the Environment check answers about the built-in Alpine Linux on this phone, one by one: can its
 * programs be started straight from the app's folder, can they be started with proot, and do apk, npm and pip work
 * there. Each answer is a [Step]; [report] puts them in text that can be copied. No Android here (unit tested).
 */
class EnvCheck(
    private val proot: Proot,
    private val rootfs: File,
    private val shipped: List<File>,
    private val hostEnv: Map<String, String>,
    private val runner: CommandRunner,
) {
    enum class Status { PASS, FAIL, INFO }

    class Step(val title: String, val status: Status, val detail: String)

    /** Whether the later steps run proot with the kernel filter; the first step that works decides it. */
    private var seccomp = true

    /** The quick questions; needs the network for the package index and one small package. */
    fun basic(onStep: (Step) -> Unit): List<Step> {
        val steps = ArrayList<Step>()
        fun add(step: Step) {
            steps += step
            onStep(step)
        }
        add(files())
        if (steps.last().status == Status.FAIL) return steps
        add(direct())
        val started = started()
        add(started)
        if (started.status == Status.FAIL) {
            val again = withoutFilter()
            add(again)
            if (again.status == Status.FAIL) return steps
        }
        add(inside("apk is present", listOf("/sbin/apk", "--version"), 30_000) { it.contains("apk-tools") })
        add(inside("Package index downloads", listOf("/sbin/apk", "update", "--no-progress"), 120_000))
        add(inside("A small package installs (jq)", listOf("/sbin/apk", "add", "--no-progress", "jq"), 180_000))
        add(inside("The installed program runs", listOf("/usr/bin/jq", "--version"), 30_000) { it.startsWith("jq") })
        return steps
    }

    /** The slow questions: Node.js with npm, and Python with pip, installed with apk and then asked for their versions. */
    fun full(onStep: (Step) -> Unit): List<Step> {
        val steps = ArrayList<Step>()
        fun add(step: Step) {
            steps += step
            onStep(step)
        }
        add(inside("Node.js, npm and pip install", listOf("/sbin/apk", "add", "--no-progress", "nodejs", "npm", "py3-pip"), 900_000))
        if (steps.last().status == Status.FAIL) return steps
        add(inside("node runs", listOf("/usr/bin/node", "--version"), 60_000) { it.startsWith("v") })
        add(inside("npm runs", listOf("/usr/bin/npm", "--version", "--no-update-notifier"), 120_000))
        add(inside("npm reaches the registry", listOf("/usr/bin/npm", "view", "is-number", "version", "--no-audit", "--no-fund"), 120_000))
        add(inside("pip runs", listOf("/usr/bin/pip", "--version"), 60_000) { it.startsWith("pip") })
        add(inside("pip downloads a package", listOf("/usr/bin/pip", "--no-input", "download", "--no-deps", "six", "-d", "/tmp/pipcheck"), 180_000))
        return steps
    }

    private fun files(): Step {
        val missing = shipped.filter { !it.isFile }.map { it.name }
        val rootMissing = listOf("etc/alpine-release", "bin/busybox", "sbin/apk").filter { !File(rootfs, it).exists() }
        if (missing.isEmpty() && rootMissing.isEmpty()) return Step("Files are in place", Status.PASS, "proot, its loader and libraries, and Alpine Linux.")
        val what = buildString {
            if (missing.isNotEmpty()) append("The app is missing: ${missing.joinToString()}. ")
            if (rootMissing.isNotEmpty()) append("Alpine Linux is missing: ${rootMissing.joinToString()}. Set up the terminal first.")
        }
        return Step("Files are in place", Status.FAIL, what.trim())
    }

    private fun direct(): Step {
        val busybox = File(rootfs, "bin/busybox")
        val out = runner.run(listOf(busybox.absolutePath, "echo", "direct"), hostEnv, 15_000)
        return if (out.ok) {
            Step("Alpine program started without proot", Status.INFO, "It worked, so proot may not be needed on this phone.")
        } else {
            Step("Alpine program started without proot", Status.INFO, "It does not start (${describe(out)}), as expected: proot is needed.")
        }
    }

    private fun started(): Step = inside("proot starts an Alpine program", listOf("/bin/busybox", "echo", "proot-ok"), 30_000) { "proot-ok" in it }

    private fun withoutFilter(): Step {
        seccomp = false
        val step = inside("proot starts it with the filter off", listOf("/bin/busybox", "echo", "proot-ok"), 30_000) { "proot-ok" in it }
        if (step.status == Status.FAIL) seccomp = true
        return step
    }

    private fun inside(title: String, command: List<String>, timeoutMs: Long, check: (String) -> Boolean = { true }): Step {
        val launch = proot.launch(command, seccomp = seccomp, hostEnv = hostEnv)
        val out = runner.run(launch.argv, launch.env, timeoutMs)
        val good = out.ok && check(out.output)
        return Step(title, if (good) Status.PASS else Status.FAIL, if (good) summary(out) else describe(out))
    }

    private fun summary(out: CommandRunner.Outcome): String {
        val line = out.output.trim().lineSequence().lastOrNull { it.isNotBlank() }.orEmpty().take(120)
        val seconds = String.format(java.util.Locale.US, "%.1f s", out.millis / 1000.0)
        return if (line.isEmpty()) seconds else "$line ($seconds)"
    }

    private fun describe(out: CommandRunner.Outcome): String {
        val head = when {
            out.problem != null -> out.problem
            out.exit == null -> "did not finish in time"
            else -> "exit code ${out.exit}"
        }
        val tail = out.output.trim().lines().takeLast(6).joinToString("\n").take(600)
        return if (tail.isEmpty()) head else "$head\n$tail"
    }

    companion object {
        /** Text for the clipboard: what was asked about the phone, then each step with its answer. */
        fun report(facts: List<Pair<String, String>>, steps: List<Step>): String = buildString {
            for ((k, v) in facts) appendLine("$k: $v")
            appendLine()
            for (s in steps) {
                val mark = when (s.status) { Status.PASS -> "PASS"; Status.FAIL -> "FAIL"; Status.INFO -> "INFO" }
                appendLine("[$mark] ${s.title}")
                if (s.detail.isNotBlank()) for (line in s.detail.lines()) appendLine("       $line")
            }
        }.trimEnd()
    }
}
