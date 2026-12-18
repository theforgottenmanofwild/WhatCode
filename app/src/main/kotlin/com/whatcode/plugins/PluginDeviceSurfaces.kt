package com.whatcode.plugins

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.whatcode.MainActivity
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicBoolean
import com.whatcode.plugins.api.TerminalSurface
import com.whatcode.plugins.api.TermRun
import com.whatcode.terminal.TerminalHub
import com.whatcode.terminal.JobClient
import com.whatcode.terminal.BuiltinEnv
import com.whatcode.lsp.jobEnvironmentFor
import com.whatcode.lsp.followJob
import com.whatcode.lsp.ensureTerminalServer
import com.whatcode.lsp.TermuxJobEnvironment
import com.whatcode.lsp.BuiltinJobEnvironment
import com.whatcode.git.GitHub
import com.whatcode.git.GitResult
import com.whatcode.git.GitRunOptions
import com.whatcode.plugins.api.ClipboardSurface
import com.whatcode.plugins.api.GitCalls
import com.whatcode.plugins.api.GitRun
import com.whatcode.plugins.api.GitSurface
import com.whatcode.plugins.api.NotifySurface

/** The phone's clipboard, as plain text only. Used on the screen's thread. */
class PluginClipboard(private val activity: Activity) : ClipboardSurface {
    private val manager get() = activity.getSystemService(ClipboardManager::class.java)

    override val canRead: Boolean get() = activity.hasWindowFocus()

    override fun read(): String? = manager.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()

    override fun write(text: String): Boolean = try {
        manager.setPrimaryClip(ClipData.newPlainText("WhatCode plugin", text))
        true
    } catch (e: RuntimeException) {
        false
    }
}

/** Git as the app's own screens run it, with no login handed over. */
object PluginGit : GitSurface {
    override fun run(cwd: String, args: List<String>, stdin: String, done: (GitRun) -> Unit) {
        GitHub.client.run(cwd, args, GitRunOptions(stdin = stdin, maxBytes = if (args.first() == "diff") GitCalls.MAX_DIFF + 1 else 0)) { r ->
            done(
                when (r) {
                    is GitResult.Ok -> GitRun(r.value.exit, r.value.out, r.value.err)
                    is GitResult.Failed -> GitRun(-1, "", "", r.failure.words())
                },
            )
        }
    }
}

/** Runs a program as a job of the terminal server, in the environment the person chose for the terminal. */
class PluginTerminal(private val context: Context) : TerminalSurface {

    override fun run(cwd: String, argv: List<String>, timeoutMs: Long, maxBytes: Int, done: (TermRun) -> Unit): () -> Unit {
        val stopped = AtomicBoolean()
        val finished = AtomicBoolean()
        val jobId = AtomicReference<String?>()
        val client = JobClient({ TerminalHub.currentEndpoint() })
        fun stopNow(force: Boolean) {
            val id = jobId.get() ?: return
            Thread { runCatching { client.stop(id, force) } }.start()
        }
        fun finish(run: TermRun) {
            if (finished.compareAndSet(false, true)) done(run)
        }
        Thread({
            val text = StringBuilder()
            var cut = false
            try {
                ensureTerminalServer()
                val environment = jobEnvironmentFor(
                    TerminalHub.settings.backend,
                    BuiltinJobEnvironment({ BuiltinEnv.proot(context) }, { BuiltinEnv.hostEnv() }),
                    TermuxJobEnvironment(),
                )
                val spec = environment.spec(
                    id = "plugin-" + System.currentTimeMillis(), kind = "other", name = "Plugin command", belongsTo = cwd,
                    command = argv, cwd = cwd, binds = listOf(cwd), leaseSeconds = LEASE_SECONDS,
                )
                if (stopped.get()) return@Thread finish(TermRun(null, "", failed = "Stopped."))
                val id = client.run(spec)
                jobId.set(id)
                if (stopped.get()) stopNow(false)
                var timedOut = false
                val timer = Thread({
                    try {
                        Thread.sleep(timeoutMs)
                        timedOut = true
                        stopNow(false)
                        Thread.sleep(3_000)
                        stopNow(true)
                    } catch (_: InterruptedException) {
                    }
                }, "plugin-command-timer").apply { isDaemon = true; start() }
                var code: Int? = null
                var failure: String? = null
                followJob(client, id, "command", { Thread.sleep(it) }, POLL_MS, { chunk ->
                    if (text.length < maxBytes) text.append(chunk.take(maxBytes - text.length)) else cut = true
                    if (text.length >= maxBytes && chunk.isNotEmpty()) cut = true
                }) { c, f ->
                    code = c
                    failure = f
                }
                timer.interrupt()
                finish(TermRun(if (timedOut || stopped.get()) null else code, text.toString(), cut, timedOut, failure))
            } catch (e: Exception) {
                finish(TermRun(null, text.toString(), cut, false, e.message ?: e.javaClass.simpleName))
            }
        }, "plugin-command").apply { isDaemon = true; start() }
        return {
            stopped.set(true)
            stopNow(false)
        }
    }

    private companion object {
        const val POLL_MS = 400L
        const val LEASE_SECONDS = 120
    }
}

/** The notifications of plugins. [ask] asks the person to let the app show notifications. */
class PluginNotify(private val context: Context, private val ask: () -> Unit) : NotifySurface {
    private val manager get() = context.getSystemService(NotificationManager::class.java)

    private fun tag(plugin: String, key: String) = "$plugin $key"

    override fun post(plugin: String, pluginName: String, key: String, title: String, text: String): String? {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ask()
            return "WhatCode is not allowed to show notifications."
        }
        if (!manager.areNotificationsEnabled()) return "Notifications are switched off for WhatCode."
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Plugins", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_more)
            .setContentTitle("$pluginName: $title")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(tag(plugin, key), ID, notification)
        return null
    }

    override fun cancel(plugin: String, key: String) = manager.cancel(tag(plugin, key), ID)

    private companion object {
        const val CHANNEL = "plugins"
        const val ID = 42
    }
}
