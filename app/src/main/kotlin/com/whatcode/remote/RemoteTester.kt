package com.whatcode.remote

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import com.whatcode.ui.AppTheme

/**
 * Runs the Test of a connection off the main thread and shows what happened in [status]: it worked, what failed in plain
 * words, or a question (trust this server? what is the password?). Used by the connection pop-up and by the list.
 * A test that is cancelled is not waited for; its answer is thrown away.
 */
class RemoteTester(
    private val activity: Activity,
    private val store: RemoteStore,
    private val status: TextView,
    private val onBusy: (Boolean) -> Unit = {},
) {
    private val palette = AppTheme.palette(activity)
    private var token = 0

    var running = false
        private set

    fun start(connection: RemoteConnection, typed: String? = null) {
        val mine = ++token
        running = true
        onBusy(true)
        status.setTextColor(palette.muted)
        status.text = "Connecting to ${connection.host}\u2026"
        Thread {
            val result = RemoteCheck(store).run(connection, typed)
            activity.runOnUiThread {
                if (mine != token || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                running = false
                onBusy(false)
                show(connection, typed, result)
            }
        }.start()
    }

    fun cancel() {
        if (!running) return
        token++
        running = false
        onBusy(false)
        status.setTextColor(palette.muted)
        status.text = "Cancelled."
    }

    /** The screen is going away: nothing more is shown. */
    fun stop() {
        token++
        running = false
    }

    private fun show(c: RemoteConnection, typed: String?, result: CheckResult) {
        when (result) {
            is CheckResult.Connected -> {
                status.setTextColor(palette.text)
                status.text = result.summary
            }
            is CheckResult.NeedsTrust -> askTrust(c, typed, result)
            is CheckResult.Failed -> failed(c, typed, result.failure)
        }
    }

    private fun failed(c: RemoteConnection, typed: String?, failure: RemoteFailure) {
        if (failure.kind == FailureKind.NEEDS_PASSWORD) {
            askPassword(c)
            return
        }
        status.setTextColor(palette.accent)
        status.text = failure.message
        if (failure.kind == FailureKind.HOST_KEY_CHANGED || failure.kind == FailureKind.CERT_CHANGED) warnChanged(c, typed, failure)
    }

    private fun askTrust(c: RemoteConnection, typed: String?, needs: CheckResult.NeedsTrust) {
        status.setTextColor(palette.muted)
        status.text = "Waiting for you to trust the server."
        val what = if (needs.ssh) "host key" else "certificate"
        val dialog = AppTheme.dialogBuilder(activity)
            .setTitle(if (needs.ssh) "Trust this server?" else "Trust this certificate?")
            .setMessage(
                "This is the first time you connect to ${c.host}:${c.port}. Its $what is:\n\n${needs.identity.details}\n\n" +
                    "Trust it only if you know it is your server, for example by comparing it with what the server shows.",
            )
            .setPositiveButton("Trust") { _, _ ->
                store.trust(c.id, needs.identity.fingerprint)
                start(c, typed)
            }
            .setNegativeButton("Do not trust") { _, _ -> refused() }
            .setOnCancelListener { refused() }
            .show()
        AppTheme.styleDialog(dialog, activity)
    }

    private fun refused() {
        status.setTextColor(palette.accent)
        status.text = "Not trusted, so nothing was sent to the server."
    }

    private fun askPassword(c: RemoteConnection) {
        status.setTextColor(palette.muted)
        status.text = "Type the password to continue."
        val input = EditText(activity).apply {
            hint = "Password for ${c.user.ifBlank { "this server" }}"
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val box = FrameLayout(activity).apply {
            val side = (20 * resources.displayMetrics.density).toInt()
            setPadding(side, (8 * resources.displayMetrics.density).toInt(), side, 0)
            addView(input)
        }
        val dialog = AppTheme.dialogBuilder(activity).setTitle("Password").setView(box)
            .setPositiveButton("Connect") { _, _ ->
                val typed = input.text.toString()
                if (typed.isEmpty()) {
                    status.text = "No password was typed."
                } else {
                    start(c, typed)
                }
            }
            .setNegativeButton("Cancel") { _, _ -> status.text = "Cancelled." }
            .show()
        AppTheme.styleDialog(dialog, activity)
    }

    /** The server is not who it was: a loud warning, and a deliberate way to look again. */
    private fun warnChanged(c: RemoteConnection, typed: String?, failure: RemoteFailure) {
        val dialog = AppTheme.dialogBuilder(activity)
            .setTitle("Warning: the server has changed")
            .setMessage(
                failure.message + "\n\nSomeone may be pretending to be your server. Do not go on unless you know the server " +
                    "was reinstalled or got a new key. Nothing was sent to it.",
            )
            .setPositiveButton("Keep refusing", null)
            .setNeutralButton("Forget the old one") { _, _ ->
                store.trust(c.id, null)
                start(c, typed)
            }
            .show()
        AppTheme.styleDialog(dialog, activity)
    }
}
