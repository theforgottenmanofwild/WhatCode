package com.whatcode.plugins

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.whatcode.plugins.runtime.LogEntry
import com.whatcode.plugins.runtime.LogKind
import com.whatcode.plugins.runtime.LogLevel
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage
import com.whatcode.ui.ThemedPopup
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One plugin's log: what it wrote, what it threw, what it was refused and why it was stopped. Newest first. */
class PluginLogActivity : SettingsPage("Plugin log") {

    private val id get() = intent.getStringExtra(EXTRA_ID).orEmpty()
    private val handler = Handler(Looper.getMainLooper())
    private var only: LogKind? = null
    private var shown = -1L

    private val watch = object : Runnable {
        override fun run() {
            if (built && PluginHub.logs.version != shown) render()
            handler.postDelayed(this, 1_000)
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(watch)
    }

    override fun onPause() {
        handler.removeCallbacks(watch)
        super.onPause()
    }

    override fun render() {
        content.removeAllViews()
        shown = PluginHub.logs.version
        val all = PluginHub.logs.entries(id)
        val lines = all.filter { only == null || it.kind == only }

        val filter = wide("Show   ·   ${only?.label ?: "Everything"}  ▾") {}
        filter.setOnClickListener {
            val popup = ThemedPopup(this, filter)
            popup.menu.add(0, 0, 0, "Everything")
            LogKind.values().forEachIndexed { i, kind -> popup.menu.add(0, i + 1, i + 1, kind.label) }
            popup.setOnMenuItemClickListener { item ->
                only = LogKind.values().getOrNull(item.itemId - 1)
                render()
                true
            }
            popup.show()
        }
        content.addView(filter, row())
        content.addView(wide("Copy what is shown") { copy(lines) }, row())
        content.addView(wide("Clear") { PluginHub.logs.clear(id); render() }, row())
        content.addView(muted("The log is kept while WhatCode runs."))

        if (lines.isEmpty()) {
            content.addView(muted("Nothing here.").apply { setPadding(0, dp(16), 0, 0) })
            return
        }
        for (entry in lines.asReversed()) {
            content.addView(
                TextView(this).apply {
                    text = line(entry)
                    typeface = Typeface.MONOSPACE
                    textSize = 12f
                    setTextColor(if (entry.level == LogLevel.ERROR) PluginUi.danger(palette) else colorText)
                    setTextIsSelectable(true)
                    background = AppTheme.card(this@PluginLogActivity, palette, 10f)
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) },
            )
        }
    }

    private fun row() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) }

    private fun line(e: LogEntry) = "${SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(e.time))}  ${e.kind.label}\n${e.text}"

    private fun copy(lines: List<LogEntry>) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Plugin log", lines.joinToString("\n") { line(it) }.take(200_000)))
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val EXTRA_ID = "id"

        fun intentFor(context: Context, id: String): Intent =
            Intent(context, PluginLogActivity::class.java).putExtra(EXTRA_ID, id)
    }
}
