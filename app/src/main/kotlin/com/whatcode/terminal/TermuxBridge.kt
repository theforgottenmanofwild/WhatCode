package com.whatcode.terminal

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Talks to Termux through its run-command service. */
class TermuxBridge(private val context: Context) : TermuxChecks.Termux {

    override fun installed(): Boolean = version() != null

    fun version(): String? = try {
        context.packageManager.getPackageInfo(PACKAGE, 0).versionName ?: "unknown"
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    override fun permissionGranted(): Boolean =
        context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    override fun run(script: String): RunResult? = runAndWait(script, 20)

    /** Runs [script] and waits up to [seconds] for its result. Never call it on the main thread. */
    fun runAndWait(script: String, seconds: Long): RunResult? {
        val latch = CountDownLatch(1)
        val answer = AtomicReference<RunResult>()
        val id = start(ServerFiles.TERMUX_BASH, listOf("-c", script)) {
            answer.set(it)
            latch.countDown()
        }
        if (!latch.await(seconds, TimeUnit.SECONDS)) waiting.remove(id)
        return answer.get()
    }

    /** Starts [path] in the background in Termux; [done] gets the result when the program ends, or at once on refusal. */
    fun start(path: String, arguments: List<String>, done: (RunResult) -> Unit): Int {
        // Numbers start from the clock, so a result meant for an earlier run of the app is never taken for a new one.
        val id = next.incrementAndGet()
        waiting[id] = done
        try {
            val back = Intent(context, TermuxResultReceiver::class.java).putExtra(EXTRA_ID, id)
            // Termux adds the result to this intent, so it has to be changeable.
            val flags = PendingIntent.FLAG_ONE_SHOT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val intent = Intent("com.termux.RUN_COMMAND")
                .setClassName(PACKAGE, "com.termux.app.RunCommandService")
                .putExtra("com.termux.RUN_COMMAND_PATH", path)
                .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arguments.toTypedArray())
                .putExtra("com.termux.RUN_COMMAND_WORKDIR", ServerFiles.TERMUX_HOME)
                .putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
                .putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", PendingIntent.getBroadcast(context, id, back, flags))
            if (context.startForegroundService(intent) == null) throw IllegalStateException("Termux's command service was not found")
        } catch (e: RuntimeException) {
            waiting.remove(id)?.invoke(RunResult(-1, "", "", 1, e.message ?: "Termux refused the command"))
        }
        return id
    }

    fun openApp(): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(PACKAGE) ?: return false
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    companion object {
        const val PACKAGE = "com.termux"
        const val PERMISSION = "com.termux.permission.RUN_COMMAND"
        const val EXTRA_ID = "run_id"
        private val next = AtomicInteger((System.currentTimeMillis() % 1_000_000_000).toInt())
        internal val waiting = ConcurrentHashMap<Int, (RunResult) -> Unit>()
    }
}

/** Receives what Termux reports about a command. Not exported: Termux reaches it through the pending intent only. */
class TermuxResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val done = TermuxBridge.waiting.remove(intent.getIntExtra(TermuxBridge.EXTRA_ID, -1)) ?: return
        val b = intent.getBundleExtra("result")
        done(
            if (b == null) RunResult(-1, "", "", 1, "Termux sent no result")
            else RunResult(
                b.getInt("exitCode", -1), b.getString("stdout").orEmpty(), b.getString("stderr").orEmpty(),
                b.getInt("err", -1), b.getString("errmsg").orEmpty(),
            )
        )
    }
}
