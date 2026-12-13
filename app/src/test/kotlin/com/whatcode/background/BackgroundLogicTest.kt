package com.whatcode.background

import com.whatcode.processes.Kind
import com.whatcode.processes.ProcessInfo
import com.whatcode.processes.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundLogicTest {

    private fun row(id: String, kind: Kind, status: Status = Status.RUNNING, busy: Boolean = false) =
        ProcessInfo(id, kind, id, "", null, 0L, status, busy = busy)

    @Test
    fun countsWhatIsWorthKeeping() {
        val load = BackgroundLogic.load(
            listOf(
                row("t1", Kind.TERMINAL, busy = true),
                row("t2", Kind.TERMINAL),
                row("t3", Kind.TERMINAL, Status.STOPPED),
                row("preview:1", Kind.PREVIEW),
                row("job-7", Kind.JOB),
                row("task:3", Kind.JOB),
                row("child:4", Kind.JOB),
                row("lsp", Kind.LANGUAGE_SERVER),
                row("server", Kind.TERMINAL_SERVER),
            )
        )
        assertEquals(Load(terminals = 2, busyTerminals = 1, servers = 1, jobs = 1, tasks = 2), load)
    }

    @Test
    fun languageServersAloneKeepNothing() {
        assertTrue(BackgroundLogic.load(listOf(row("lsp", Kind.LANGUAGE_SERVER), row("srv", Kind.TERMINAL_SERVER))).isEmpty)
    }

    @Test
    fun failedAndStoppedRowsDoNotCount() {
        val load = BackgroundLogic.load(listOf(row("preview:1", Kind.PREVIEW, Status.FAILED), row("t", Kind.TERMINAL, Status.STOPPING)))
        assertTrue(load.isEmpty)
    }

    @Test
    fun summaryNamesEachKindOnce() {
        assertEquals("1 terminal session", BackgroundLogic.summary(Load(terminals = 1)))
        assertEquals("2 terminal sessions and 1 preview server", BackgroundLogic.summary(Load(terminals = 2, servers = 1)))
        assertEquals(
            "3 terminal sessions, 2 preview servers and 3 jobs",
            BackgroundLogic.summary(Load(terminals = 3, servers = 2, jobs = 1, tasks = 2)),
        )
        assertEquals("Nothing is running", BackgroundLogic.summary(Load()))
    }

    private val run = RunCommand("/home/me/app", "npm start")
    private val expected = Expected(Load(terminals = 2, busyTerminals = 1, servers = 1, jobs = 1, tasks = 1), 1000L, run)

    @Test
    fun terminalSessionsThatTheServerStillHoldsAreNotLost() {
        val lost = BackgroundLogic.lost(expected, serverAnswers = true, serverSessions = 2)
        assertEquals(Load(terminals = 0, busyTerminals = 0, servers = 1, jobs = 0, tasks = 1), lost)
    }

    @Test
    fun everythingIsLostWhenTheServerIsGone() {
        assertEquals(expected.load, BackgroundLogic.lost(expected, serverAnswers = false, serverSessions = 0))
    }

    @Test
    fun aServerWithNoSessionsHoldsNothing() {
        val lost = BackgroundLogic.lost(expected, serverAnswers = true, serverSessions = 0)
        assertEquals(2, lost.terminals)
        assertEquals(0, lost.jobs)
    }

    @Test
    fun nothingToSayWhenOnlyKeptThingsRan() {
        val only = Expected(Load(terminals = 1), 1L, null)
        assertTrue(BackgroundLogic.lost(only, serverAnswers = true, serverSessions = 1).isEmpty)
    }

    @Test
    fun restartReopensTabsAndRerunsOnlyWhatRanBefore() {
        val lost = BackgroundLogic.lost(expected, serverAnswers = false, serverSessions = 0)
        val plan = BackgroundLogic.restart(lost, expected)
        assertTrue(plan.reopenTabs)
        assertEquals(run, plan.rerun)

        val idle = Expected(Load(terminals = 1), 1L, run)
        val idlePlan = BackgroundLogic.restart(BackgroundLogic.lost(idle, false, 0), idle)
        assertTrue(idlePlan.reopenTabs)
        assertNull(idlePlan.rerun)
    }

    @Test
    fun aLostPreviewServerAloneRunsNoCommand() {
        val e = Expected(Load(terminals = 1, servers = 1), 1L, run)
        val lost = BackgroundLogic.lost(e, serverAnswers = true, serverSessions = 1)
        val plan = BackgroundLogic.restart(lost, e)
        assertFalse(plan.reopenTabs)
        assertNull(plan.rerun)
    }

    @Test
    fun messagesSayWhatHappenedAndWhatRestartDoes() {
        assertEquals(
            "WhatCode was stopped while 2 terminal sessions and 1 preview server were running.",
            BackgroundLogic.stoppedMessage(Load(terminals = 2, servers = 1)),
        )
        assertEquals("WhatCode was stopped while 1 job was running.", BackgroundLogic.stoppedMessage(Load(jobs = 1)))
        assertEquals(
            "Restart opens your terminal tabs again and runs \"npm start\" again in /home/me/app.",
            BackgroundLogic.restartWords(RestartPlan(true, run)),
        )
        assertEquals("", BackgroundLogic.restartWords(RestartPlan(false, null)))
    }

    @Test
    fun aLongMultiLineCommandIsShortenedInTheWords() {
        val words = BackgroundLogic.restartWords(RestartPlan(false, RunCommand("/d", "first line\nsecond line")))
        assertTrue(words.contains("first line"))
        assertFalse(words.contains("second"))
    }
}
