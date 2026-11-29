package com.whatcode.terminal

/** What Termux reported about a command. [error] is -1 when Termux itself had no complaint. */
data class RunResult(val exitCode: Int, val stdout: String, val stderr: String, val error: Int = -1, val errorMessage: String = "")

enum class TermuxProblem(val explanation: String) {
    NOT_INSTALLED("Termux is not installed."),
    NO_PERMISSION("WhatCode has not been allowed to run commands in Termux."),
    EXTERNAL_APPS_OFF("Termux does not accept commands from other apps yet."),
    NO_ANSWER("Termux did not answer. Open Termux once, then check again."),
    RUN_FAILED("Termux could not run the command."),
    UNSUPPORTED_ARCH("WhatCode has no terminal server for this processor."),
}

sealed class CheckOutcome {
    /** [installed] is the version of the server in Termux, or null when there is none. */
    data class Ready(val arch: String, val installed: String?) : CheckOutcome()
    data class Failed(val problem: TermuxProblem, val detail: String = "") : CheckOutcome()
}

/** The checks, in order, that tell whether Termux will do what the app asks. Nothing is assumed. */
object TermuxChecks {

    interface Termux {
        fun installed(): Boolean
        fun permissionGranted(): Boolean

        /** Runs [script] with Termux's shell and waits for the result; null if none came. */
        fun run(script: String): RunResult?
    }

    /** Harmless: it says which processor Termux runs for and which server is there. */
    const val PROBE = "uname -m; if [ -x \"\$HOME/.whatcode/bin/wcterm\" ]; then cat \"\$HOME/.whatcode/bin/wcterm.version\" 2>/dev/null; fi"

    fun run(termux: Termux): CheckOutcome {
        if (!termux.installed()) return CheckOutcome.Failed(TermuxProblem.NOT_INSTALLED)
        if (!termux.permissionGranted()) return CheckOutcome.Failed(TermuxProblem.NO_PERMISSION)
        return read(termux.run(PROBE))
    }

    fun read(r: RunResult?): CheckOutcome {
        if (r == null) return CheckOutcome.Failed(TermuxProblem.NO_ANSWER)
        if (r.errorMessage.contains("allow-external-apps")) {
            return CheckOutcome.Failed(TermuxProblem.EXTERNAL_APPS_OFF, r.errorMessage)
        }
        if (r.error != -1 || r.exitCode != 0) {
            return CheckOutcome.Failed(TermuxProblem.RUN_FAILED, r.errorMessage.ifBlank { r.stderr.trim() })
        }
        val lines = r.stdout.trim().lines()
        val arch = ServerFiles.arch(lines.first().trim())
            ?: return CheckOutcome.Failed(TermuxProblem.UNSUPPORTED_ARCH, lines.first())
        return CheckOutcome.Ready(arch, lines.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() })
    }
}
