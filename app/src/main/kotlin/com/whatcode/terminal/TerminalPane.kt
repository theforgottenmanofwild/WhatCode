package com.whatcode.terminal

import com.whatcode.settings.Tweaks
import com.whatcode.settings.TweakSettings
import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.TabStrip
import com.whatcode.run.LocalUrls
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons

/**
 * The tabs, the showing terminal, the "Disconnected" bar and the extra keys. A screen has one of these and moves it
 * between the terminal screen and the editor's quick panel, so both show the same tab in the same state.
 */
class TerminalPane(
    private val activity: Activity,
    private val palette: AppTheme.Palette,
    private val onNewTab: () -> Unit,
    private val onOpenLink: (String) -> Unit,
    /** A program in the shown tab serves on this phone: the person may open it in the web view. */
    private val onOpenLocal: (String) -> Unit = {},
) : TerminalHub.Ui {

    val terminal = TerminalView(activity)
    private val keys = ExtraKeys(activity, palette, terminal)

    private val tabs = TabStrip(
        activity, palette,
        onSelect = { TerminalHub.select(it) },
        onClose = { i -> TerminalHub.sessions.getOrNull(i)?.let { TerminalHub.close(it) } },
        onMenu = { _, _ -> },
        always = true,
    )

    private val bar = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(palette.accentSoft)
        setPadding(dp(12), 0, dp(4), 0)
        visibility = View.GONE
    }
    private val barText = TextView(activity).apply {
        setTextColor(palette.text)
        textSize = 13f
        maxLines = 2
    }
    private val serving = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(palette.accentSoft)
        setPadding(dp(12), 0, dp(4), 0)
        visibility = View.GONE
    }
    private val servingText = TextView(activity).apply {
        setTextColor(palette.text)
        textSize = 13f
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
    }
    private var servingUrl: String? = null
    private var dismissedUrl: String? = null
    private val tweaks = TweakSettings(activity)
    private var lastLook = 0L
    private val look = Runnable { lookForAddress() }
    private val empty = TextView(activity).apply {
        text = "No terminal is open.\nTap here to open one."
        gravity = Gravity.CENTER
        textSize = 14f
        setTextColor(palette.muted)
        setBackgroundColor(palette.editor)
        setOnClickListener { onNewTab() }
    }

    val view = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(palette.editor)
    }

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    init {
        val top = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(palette.surface)
        }
        top.addView(tabs.view, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        top.addView(
            Icons.button(activity, Icon.PLUS, "New terminal tab", palette.text) { onNewTab() },
            LinearLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.MATCH_PARENT),
        )
        view.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)))

        bar.addView(barText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(
            TextView(activity).apply {
                text = "Reconnect"
                setTextColor(palette.accent)
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(12), 0, dp(12), 0)
                setOnClickListener {
                    val now = TerminalHub.current
                    if (now != null && now.isLink) {
                        now.reconnect()
                        return@setOnClickListener
                    }
                    TerminalHub.ensureServer { failed ->
                        if (failed != null) barText.text = "${failed.problem.explanation} ${failed.detail}".trim()
                    }
                }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)),
        )
        view.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        serving.addView(servingText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        serving.addView(
            TextView(activity).apply {
                text = "Open in web view"
                setTextColor(palette.accent)
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(12), 0, dp(12), 0)
                setOnClickListener { servingUrl?.let(onOpenLocal) }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)),
        )
        serving.addView(
            Icons.button(activity, Icon.CLOSE, "Hide", palette.muted) {
                dismissedUrl = servingUrl
                serving.visibility = View.GONE
            },
            LinearLayout.LayoutParams(dp(34), dp(34)),
        )
        view.addView(serving, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val middle = FrameLayout(activity)
        middle.addView(terminal, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        middle.addView(empty, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        view.addView(middle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        view.addView(keys.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        terminal.modifiers = keys
        terminal.onOpenLink = onOpenLink
        terminal.onFontSize = { TerminalHub.settings.fontSize = it }
        terminal.onCloseRequest = { TerminalHub.close(it) }
        apply()
    }

    /** Reads the settings again; they take effect on the open tabs at once. */
    fun apply() {
        val s = TerminalHub.settings
        terminal.configure(s, TerminalColors.of(activity, s.colors))
        keys.view.visibility = if (s.extraKeys) View.VISIBLE else View.GONE
        keys.render(if (s.extraKeys) s.keys else emptyList(), s.haptic)
        TerminalHub.applyScrollback()
        tabsChanged()
    }

    override fun tabsChanged() {
        val sessions = TerminalHub.sessions
        tabs.render(sessions.map { TabStrip.Label(it.title, false) }, TerminalHub.active)
        // The strip hides itself with nothing in it, but its place stays for the + button.
        if (sessions.isEmpty()) tabs.view.visibility = View.INVISIBLE
        val current = TerminalHub.current
        terminal.show(current)
        terminal.visibility = if (current == null) View.INVISIBLE else View.VISIBLE
        empty.visibility = if (current == null) View.VISIBLE else View.GONE
        val lost = current?.state == SessionState.DISCONNECTED
        bar.visibility = if (lost) View.VISIBLE else View.GONE
        if (lost) barText.text = "Disconnected"
        lookForAddress()
    }

    override fun screenChanged(session: TerminalSession) {
        terminal.requestFrame(session)
        if (session === TerminalHub.current) {
            // Looking at the screen's text once in a while is enough: a server prints its address once.
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastLook > tweaks[Tweaks.TERM_SCAN]) {
                lastLook = now
                view.post(look)
            }
        }
    }

    /** Shows the bar for the address of a program that serves on this phone, when one is on the shown tab's screen. */
    private fun lookForAddress() {
        val current = TerminalHub.current
        val found = current?.emulator?.screenText()?.takeIf { tweaks.on(Tweaks.TERM_BANNER) }?.let { LocalUrls.find(it) }
        if (found == null || found == dismissedUrl) {
            servingUrl = found
            serving.visibility = View.GONE
            return
        }
        servingUrl = found
        servingText.text = found
        serving.visibility = View.VISIBLE
    }

    override fun bell(session: TerminalSession) {
        if (session !== TerminalHub.current || !view.isShown) return
        when (TerminalHub.settings.bell) {
            com.whatcode.settings.TerminalSettings.Bell.VIBRATE ->
                terminal.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            com.whatcode.settings.TerminalSettings.Bell.FLASH -> terminal.flash()
            com.whatcode.settings.TerminalSettings.Bell.NONE -> {}
        }
    }
}
