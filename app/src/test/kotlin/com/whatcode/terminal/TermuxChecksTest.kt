package com.whatcode.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

class TermuxChecksTest {

    private class Fake(val there: Boolean = true, val allowed: Boolean = true, val answer: RunResult? = null) : TermuxChecks.Termux {
        var runs = 0
        override fun installed() = there
        override fun permissionGranted() = allowed
        override fun run(script: String): RunResult? {
            runs++
            return answer
        }
    }

    private fun problem(t: Fake) = (TermuxChecks.run(t) as CheckOutcome.Failed).problem

    @Test
    fun theChecksStopAtTheFirstThatFails() {
        val missing = Fake(there = false, allowed = false)
        assertEquals(TermuxProblem.NOT_INSTALLED, problem(missing))
        val refused = Fake(allowed = false)
        assertEquals(TermuxProblem.NO_PERMISSION, problem(refused))
        assertEquals(0, missing.runs + refused.runs)
    }

    @Test
    fun externalAppsOffIsRecognised() {
        val answer = RunResult(-1, "", "", 2, "RUN_COMMAND requires `allow-external-apps` property to be set to `true`")
        assertEquals(TermuxProblem.EXTERNAL_APPS_OFF, problem(Fake(answer = answer)))
    }

    @Test
    fun silenceAndFailuresAreTold() {
        assertEquals(TermuxProblem.NO_ANSWER, problem(Fake()))
        assertEquals(TermuxProblem.RUN_FAILED, problem(Fake(answer = RunResult(1, "", "boom"))))
        assertEquals(TermuxProblem.UNSUPPORTED_ARCH, problem(Fake(answer = RunResult(0, "mips\n", ""))))
    }

    @Test
    fun aGoodAnswerGivesTermuxsArchitectureAndTheInstalledServer() {
        assertEquals(CheckOutcome.Ready("arm", "3"), TermuxChecks.run(Fake(answer = RunResult(0, "armv8l\n3\n", ""))))
        assertEquals(CheckOutcome.Ready("aarch64", null), TermuxChecks.run(Fake(answer = RunResult(0, "aarch64\n", ""))))
    }
}
