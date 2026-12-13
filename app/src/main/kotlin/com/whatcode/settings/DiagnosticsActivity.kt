package com.whatcode.settings

import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.whatcode.ErrorLog
import com.whatcode.diagnostics.Diagnostics
import com.whatcode.files.SharedFiles
import com.whatcode.ui.SettingsPage

/**
 * Settings > Share diagnostics: shows the report exactly as it would be sent, and hands it as a file to the app the
 * person picks. Nothing leaves the phone without that.
 */
class DiagnosticsActivity : SettingsPage("Share diagnostics") {

    private var report: String? = null
    private var failed = false

    override fun onResume() {
        super.onResume()
        load()
    }

    override fun render() {
        content.removeAllViews()
        content.addView(
            muted(
                "One text file with what this phone is, the last Environment check and the error log. Passwords, " +
                    "tokens, keys and the names in folder paths are taken out, but no filter catches everything, " +
                    "so read it below before you send it.",
            ),
        )
        val text = report
        if (text == null) {
            content.addView(muted(if (failed) "The report could not be made." else "Preparing…"))
            return
        }
        content.addView(
            wide("Share diagnostics") { share(text) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(8), 0, dp(4)) },
        )
        content.addView(sectionTitle("WHAT IS IN THE FILE"))
        content.addView(TextView(this).apply {
            this.text = text
            setTextColor(colorText)
            textSize = 12f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
        })
    }

    /** Made again on every return to the page, so that an Environment check run in between is in it. */
    private fun load() {
        val app = applicationContext
        Thread {
            val made = runCatching { Diagnostics.report(app) }.onFailure { ErrorLog.log(app, "Diagnostics", it) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                report = made.getOrNull()
                failed = made.isFailure
                render()
            }
        }.start()
    }

    private fun share(text: String) {
        val shared = runCatching { SharedFiles.share(this, listOf(Diagnostics.write(this, text))) }
            .onFailure { ErrorLog.log(this, "Share diagnostics", it) }
            .getOrDefault(false)
        if (!shared) Toast.makeText(this, "The file could not be shared.", Toast.LENGTH_SHORT).show()
    }
}
