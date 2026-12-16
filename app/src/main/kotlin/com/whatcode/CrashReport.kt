package com.whatcode

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.util.Log
import kotlin.system.exitProcess

/**
 * Shows why the app stopped, so that a crash at start can still be read. The report is shown by [CrashActivity] in a
 * process of its own, which survives the one that failed.
 */
internal object CrashReport {
    const val EXTRA = "report"
    private const val PREFS = "crash_report"
    private const val SEEN = "seen"
    private const val MAX_CHARS = 40_000

    fun install(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val shown = runCatching {
                ErrorLog.log(context, "Crash", error)
                show(context, header(context) + "Thread: ${thread.name}\n\n" + Log.getStackTraceString(error))
            }.isSuccess
            if (!shown && previous != null) {
                previous.uncaughtException(thread, error)
            } else {
                Process.killProcess(Process.myPid())
                exitProcess(10)
            }
        }
    }

    /** A crash in native code or a freeze never reaches the handler above; Android records it, so it is shown next time. */
    fun showLastExit(context: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        runCatching {
            val manager = context.getSystemService(ActivityManager::class.java) ?: return
            val exit = manager.getHistoricalProcessExitReasons(context.packageName, 0, 10)
                .firstOrNull { it.processName == context.packageName } ?: return
            val kind = when (exit.reason) {
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "Crash in native code"
                ApplicationExitInfo.REASON_ANR -> "Stopped responding"
                else -> return
            }
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (prefs.getLong(SEEN, 0) == exit.timestamp) return
            prefs.edit().putLong(SEEN, exit.timestamp).apply()
            val trace = if (exit.reason == ApplicationExitInfo.REASON_ANR) {
                exit.traceInputStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            } else {
                ""
            }
            show(context, header(context) + "$kind (status ${exit.status})\n${exit.description.orEmpty()}\n\n$trace")
        }.onFailure { ErrorLog.log(context, "Reading the last exit", it) }
    }

    private fun header(context: Context): String {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        return "WhatCode $version\nAndroid ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}\n"
    }

    private fun show(context: Context, report: String) {
        context.startActivity(
            Intent(context, CrashActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(EXTRA, report.take(MAX_CHARS)),
        )
    }
}
