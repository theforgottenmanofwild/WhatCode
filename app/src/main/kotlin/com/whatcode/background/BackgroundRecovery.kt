package com.whatcode.background

import android.app.Activity
import android.content.Context
import android.widget.Toast
import com.whatcode.ErrorLog
import com.whatcode.terminal.TerminalHub
import com.whatcode.ui.AppTheme
import java.util.concurrent.Executors

/**
 * At the first start of the process: if the last run ended with terminal sessions, servers or jobs still running, says
 * that WhatCode was stopped and offers a one-tap restart. The tabs themselves are restored by [TerminalHub] already.
 */
object BackgroundRecovery {

    private val work = Executors.newSingleThreadExecutor { Thread(it, "background-recovery").apply { isDaemon = true } }
    private var offered = false

    /** Call from the editor screen's start. Does nothing after the first call in a process. Main thread. */
    fun offer(activity: Activity) {
        if (offered) return
        offered = true
        val context = activity.applicationContext
        work.execute {
            try {
                val state = BackgroundKeeper.state(context)
                val expected = state.expected()
                if (expected == null) {
                    BackgroundKeeper.recoveryChecked = true
                    return@execute
                }
                // The terminal server may have outlived the app; what it still holds was not lost.
                val sessions = TerminalHub.runningSessions()
                val lost = BackgroundLogic.lost(expected, sessions != null, sessions ?: 0)
                state.clear()
                BackgroundKeeper.recoveryChecked = true
                if (lost.isEmpty) return@execute
                val plan = BackgroundLogic.restart(lost, expected)
                activity.runOnUiThread { if (!activity.isFinishing) show(activity, lost, plan) }
            } catch (e: Exception) {
                BackgroundKeeper.recoveryChecked = true
                ErrorLog.log(context, "Checking whether the last run was stopped", e)
            }
        }
    }

    private fun show(activity: Activity, lost: Load, plan: RestartPlan) {
        val words = BackgroundLogic.restartWords(plan)
        val dialog = AppTheme.dialogBuilder(activity)
            .setTitle("Was stopped")
            .setMessage(BackgroundLogic.stoppedMessage(lost) + if (words.isEmpty()) "" else "\n\n$words")
            .setNegativeButton("Dismiss", null)
        if (words.isNotEmpty()) dialog.setPositiveButton("Restart") { _, _ -> restart(activity, plan) }
        dialog.show()
    }

    private fun restart(context: Context, plan: RestartPlan) {
        TerminalHub.ensureServer { failed ->
            if (failed != null) {
                Toast.makeText(context, "Could not restart: ${failed.problem.explanation}", Toast.LENGTH_LONG).show()
                return@ensureServer
            }
            val run = plan.rerun
            if (run != null) TerminalHub.runIn(run.dir, run.command)
            Toast.makeText(context, "Restarted", Toast.LENGTH_SHORT).show()
        }
    }
}
