package com.whatcode.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.whatcode.processes.AppProcesses
import com.whatcode.terminal.BuiltinEnv
import com.whatcode.terminal.EnvCheck
import com.whatcode.terminal.ProcessRunner
import com.whatcode.ui.SettingsPage

/**
 * Settings > Tools > Terminal > Environment check: runs programs of the built-in Alpine Linux and shows, step by step,
 * what works on this phone (starting them with proot, apk, Node.js with npm, Python with pip). The result can be
 * copied.
 */
class EnvCheckActivity : SettingsPage("Environment check") {

    private val steps = ArrayList<EnvCheck.Step>()
    private var running: String? = null

    override fun render() {
        content.removeAllViews()
        content.addView(
            muted(
                "Runs programs of the built-in Alpine Linux and shows which of them work on this phone. The quick check " +
                    "downloads the package list and one small package. The full check also installs Node.js, npm and " +
                    "Python with pip, which downloads about 100 MB. Set up the terminal first.",
            ),
        )
        content.addView(sectionTitle("CHECKS"))
        val idle = running == null
        content.addView(
            wide(if (idle) "Run quick check" else "Running…") { start(full = false) }.apply { isEnabled = idle },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
        )
        content.addView(
            wide("Run full check") { start(full = true) }.apply { isEnabled = idle },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(4), 0, dp(4)) },
        )
        if (steps.isEmpty()) return
        content.addView(sectionTitle("RESULT"))
        content.addView(TextView(this).apply {
            text = EnvCheck.report(facts(), steps)
            setTextColor(colorText)
            textSize = 12f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
        })
        content.addView(
            wide("Copy result") { copy() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(12), 0, dp(4)) },
        )
    }

    private fun start(full: Boolean) {
        if (running != null) return
        val app = applicationContext
        running = if (full) "full" else "quick"
        if (!full) steps.clear()
        render()
        Thread {
            val check = try {
                EnvCheck(
                    BuiltinEnv.proot(app), BuiltinEnv.rootfsDir(app), BuiltinEnv.prootFiles(app), BuiltinEnv.hostEnv(), ProcessRunner { _, process -> AppProcesses.child(app, "Environment check", process) },
                )
            } catch (e: Exception) {
                runOnUiThread {
                    steps.add(EnvCheck.Step("Start the check", EnvCheck.Status.FAIL, e.message ?: "unknown error"))
                    running = null
                    if (!isDestroyed) render()
                }
                return@Thread
            }
            val each = { step: EnvCheck.Step ->
                runOnUiThread {
                    steps.add(step)
                    if (!isDestroyed) render()
                }
            }
            try {
                if (full) check.full(each) else check.basic(each)
            } catch (e: Exception) {
                each(EnvCheck.Step("The check stopped", EnvCheck.Status.FAIL, e.message ?: "unknown error"))
            }
            runOnUiThread {
                running = null
                if (!isDestroyed) render()
            }
        }.start()
    }

    private fun facts(): List<Pair<String, String>> = listOf(
        "Device" to "${Build.MANUFACTURER} ${Build.MODEL}",
        "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        "App targets API" to applicationInfo.targetSdkVersion.toString(),
        "ABIs" to Build.SUPPORTED_ABIS.joinToString(),
        "Alpine" to (BuiltinEnv.installedRelease(this) ?: "not installed"),
        "proot" to runCatching { assets.open("proot/VERSION").use { it.readBytes().toString(Charsets.UTF_8).trim() } }.getOrDefault("unknown"),
    )

    private fun copy() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Environment check", EnvCheck.report(facts(), steps)))
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
    }
}
