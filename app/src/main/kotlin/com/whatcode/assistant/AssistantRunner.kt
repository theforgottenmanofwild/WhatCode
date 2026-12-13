package com.whatcode.assistant

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.ErrorLog
import com.whatcode.git.GitUi
import com.whatcode.hosting.HttpsHostHttp
import com.whatcode.hosting.savedValues
import com.whatcode.remote.KeystoreLock
import com.whatcode.remote.RemoteStore
import com.whatcode.settings.AssistantActivity
import com.whatcode.ui.AppTheme
import com.whatcode.ui.BusyDialog
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/** The saved choices, with the key in the file that is left out of every backup and locked in the Android Keystore. */
fun assistantSettings(context: Context): AssistantSettings =
    AssistantSettings(savedValues(context, AssistantSettings.FILE), savedValues(context, RemoteStore.PRIVATE_FILE), KeystoreLock())

/**
 * The screen's side of every question to the assistant: it shows exactly what would be sent, sends it only after the
 * person presses Send, waits with a box that can stop the wait, and shows the answer. Nothing is sent otherwise.
 */
class AssistantRunner(private val activity: Activity) {

    private val settings by lazy { assistantSettings(activity) }
    private val ui = Handler(Looper.getMainLooper())

    /** True when the person turned the assistant on; only then does the app offer it anywhere. */
    fun enabled(): Boolean = settings.enabled

    /** The most characters of text to put in a request. */
    fun maxChars(): Int = settings.maxChars

    /**
     * Shows [prepared] and, after Send, asks and shows the answer. When [use] is given, the answer's dialog has a button
     * called [useLabel] that hands the answer to it.
     */
    fun run(prepared: Prepared, useLabel: String? = null, use: ((String) -> Unit)? = null) {
        val endpoint = settings.endpoint
        val missing = settings.missing()
        if (missing != null || endpoint == null) return notReady(missing ?: "The address is not set.")
        confirm(prepared.title, prepared.preview(endpoint, settings.model)) { send(prepared, useLabel, use) }
    }

    private fun notReady(words: String) {
        if (!alive()) return
        val d = AppTheme.dialogBuilder(activity)
            .setTitle("The assistant is not ready")
            .setMessage(words)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Settings") { _, _ -> activity.startActivity(Intent(activity, AssistantActivity::class.java)) }
            .show()
        AppTheme.styleDialog(d, activity)
    }

    /** Everything that would be sent, in a mono font that can be selected, with Send and Cancel. */
    private fun confirm(title: String, preview: String, send: () -> Unit) {
        if (!alive()) return
        val d = AppTheme.dialogBuilder(activity)
            .setTitle(title)
            .setView(scrolling(preview, Typeface.MONOSPACE))
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Send") { _, _ -> send() }
            .show()
        AppTheme.styleDialog(d, activity)
    }

    private fun send(prepared: Prepared, useLabel: String?, use: ((String) -> Unit)?) {
        val http = HttpsHostHttp(READ_MS)
        val stopped = AtomicBoolean(false)
        val box = BusyDialog(activity, ui, "Waiting for the answer") {
            stopped.set(true)
            http.cancel()
        }
        box.start()
        Thread {
            var answer: Answer? = null
            var failure: String? = null
            try {
                answer = AssistantClient(settings, http).ask(prepared)
            } catch (e: Exception) {
                if (!stopped.get()) {
                    ErrorLog.log(activity, "Asking the assistant", e)
                    failure = if (e is IOException) e.message else null
                    if (failure.isNullOrEmpty()) failure = "The request failed."
                }
            }
            ui.post {
                box.end()
                if (stopped.get() || !alive()) return@post
                val got = answer
                if (got == null) GitUi.showMessage(activity, "The assistant could not answer", failure ?: "The request failed.")
                else showAnswer(prepared.title, got, useLabel, use)
            }
        }.start()
    }

    private fun showAnswer(title: String, answer: Answer, useLabel: String?, use: ((String) -> Unit)?) {
        val note = if (answer.cut) "\n\n(The answer stopped early because the service ran out of room.)" else ""
        val b = AppTheme.dialogBuilder(activity)
            .setTitle(title)
            .setView(scrolling(answer.text + note, Typeface.DEFAULT))
            .setNegativeButton("Close", null)
            .setNeutralButton("Copy") { _, _ -> GitUi.copy(activity, "assistant", answer.text) }
        if (use != null && useLabel != null) b.setPositiveButton(useLabel) { _, _ -> use(answer.text) }
        AppTheme.styleDialog(b.show(), activity)
    }

    private fun scrolling(text: String, face: Typeface): View {
        val p = AppTheme.palette(activity)
        val box = TextView(activity).apply {
            this.text = text
            setTextColor(p.text)
            textSize = if (face == Typeface.MONOSPACE) 12f else 14f
            typeface = face
            setTextIsSelectable(true)
            setPadding(GitUi.dp(activity, 20), GitUi.dp(activity, 8), GitUi.dp(activity, 20), GitUi.dp(activity, 8))
        }
        return ScrollView(activity).apply { addView(box) }
    }

    private fun alive() = !activity.isFinishing && !activity.isDestroyed

    private companion object {
        /** A long answer can take a while. */
        const val READ_MS = 120_000
    }
}
