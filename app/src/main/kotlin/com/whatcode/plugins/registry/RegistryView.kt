package com.whatcode.plugins.registry

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.ErrorLog
import com.whatcode.plugins.web.HttpsWeb
import com.whatcode.plugins.PluginAboutActivity
import com.whatcode.plugins.web.AboutPage
import com.whatcode.plugins.web.RepoClient
import com.whatcode.ui.AppTheme
import java.io.IOException

/** The registry the app searches, kept while the app runs so that what it has read is not read again. */
object RegistryHub {
    val client: RegistryClient by lazy { RegistryClient(HttpsRegistry(RepoClient(HttpsWeb))) }
}

/**
 * Searching the public plugin registry, for the Plugins screen and for the sidebar: a search field, the plugins that
 * match with what each asks for, and one plugin opened with its versions. Nothing is read until Search or Browse is
 * pressed. Choosing Install or a version only hands over to [onInstall], which opens the same download and permission
 * review as every other way of getting a plugin; this view installs nothing. It has no scroll of its own: put it in
 * one. What was found stays while it is off screen.
 */
class RegistryView(
    private val activity: Activity,
    private val palette: AppTheme.Palette,
    private val client: RegistryClient = RegistryHub.client,
    private val onInstall: (RegistryEntry, String?) -> Unit,
) {
    val view = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    private val ui = Handler(Looper.getMainLooper())
    private val input: EditText
    private val status: TextView
    private val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    private var results: RegistryResults? = null
    private var opened: RegistryEntry? = null
    private var versions: List<RegistryVersion>? = null
    private var versionsProblem: String? = null
    private var searchRun = 0
    private var versionsRun = 0

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    init {
        val line = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        input = EditText(activity).apply {
            hint = "Find plugins"
            setHintTextColor(palette.muted)
            setTextColor(palette.text)
            background = AppTheme.rounded(activity, palette.background, 10f, palette.outline)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            textSize = 15f
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEARCH) search(browse = false)
                action == EditorInfo.IME_ACTION_SEARCH
            }
        }
        line.addView(input, LinearLayout.LayoutParams(0, dp(48), 1f))
        val go = Button(activity).apply {
            text = "Search"
            textSize = 13f
            AppTheme.button(activity, this, palette, primary = true)
            setOnClickListener { search(browse = false) }
        }
        line.addView(go, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)).apply { setMargins(dp(8), 0, 0, 0) })
        view.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val browse = text("Browse the list", 13f, palette.accent).apply {
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(48)
            contentDescription = "Browse the plugin list without searching"
            setOnClickListener { search(browse = true) }
        }
        view.addView(browse, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        status = text("Nothing is read until you press Search.", 12f, palette.muted).apply { setPadding(0, 0, 0, dp(6)) }
        view.addView(status)
        view.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun alive(): Boolean = !activity.isFinishing && !activity.isDestroyed

    private fun hideKeyboard() {
        val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(input.windowToken, 0)
    }

    /** Runs [work] away from the screen's thread, and gives what it found, or what went wrong, to [done] on it. */
    private fun <T> background(work: () -> T, done: (T?, String?) -> Unit) {
        Thread({
            var value: T? = null
            var error: String? = null
            try {
                value = work()
            } catch (e: IOException) {
                error = e.message ?: "The plugin list could not be read."
            } catch (e: Exception) {
                ErrorLog.log(activity.applicationContext, "Plugin registry", e)
                error = "That did not work (${e.javaClass.simpleName})."
            }
            ui.post { if (alive()) done(value, error) }
        }, "plugin-registry").apply { isDaemon = true }.start()
    }

    private fun search(browse: Boolean) {
        val query = input.text.toString().trim()
        if (!browse && RegistryText.tokenize(query).isEmpty()) {
            status.text = "Type at least two letters or digits."
            return
        }
        hideKeyboard()
        val run = ++searchRun
        opened = null
        status.text = "Looking…"
        background({ if (browse) client.browse() else client.search(query) }) { found, error ->
            if (run != searchRun) return@background
            results = found
            status.text = when {
                error != null -> error
                found == null || found.entries.isEmpty() -> "No plugin matches. Try other words."
                else -> {
                    val n = found.entries.size
                    (if (n == 1) "1 plugin." else "$n plugins.") + if (found.truncated) " There are more: add words to narrow the list." else ""
                }
            }
            render()
        }
    }

    private fun render() {
        body.removeAllViews()
        val entry = opened
        if (entry != null) {
            detail(entry)
            return
        }
        val found = results ?: return
        found.entries.forEach { body.addView(row(it)) }
    }

    private fun row(entry: RegistryEntry): LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        minimumHeight = dp(48)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = AppTheme.pressable(activity, palette.surface, palette.ripple, 12f, palette.outline)
        contentDescription = "${entry.name}. ${entry.permissionSummary()}"
        addView(text(entry.name, 15f, palette.text, bold = true))
        addView(text(entry.byline(), 12f, palette.muted))
        if (entry.description.isNotEmpty()) addView(text(entry.description, 13f, palette.text).apply { maxLines = 3; setPadding(0, dp(4), 0, 0) })
        addView(text(entry.permissionSummary(), 12f, palette.muted).apply { setPadding(0, dp(4), 0, 0) })
        if (entry.stale) addView(text("Not checked lately", 12f, palette.accent))
        setOnClickListener { open(entry) }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(4), 0, dp(4)) }
    }

    private fun open(entry: RegistryEntry) {
        opened = entry
        versions = null
        versionsProblem = null
        val run = ++versionsRun
        render()
        background({ client.versions(entry) }) { found, error ->
            if (run != versionsRun) return@background
            versions = found
            versionsProblem = error
            if (opened == entry) render()
        }
    }

    private fun detail(entry: RegistryEntry) {
        val titles = results?.permissionTitles.orEmpty()
        val back = text("‹  Back to the list", 14f, palette.accent).apply {
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(48)
            setOnClickListener {
                opened = null
                versionsRun++
                render()
            }
        }
        body.addView(back)
        body.addView(text(entry.name, 20f, palette.text, bold = true))
        body.addView(text(entry.byline(), 13f, palette.muted).apply { setPadding(0, 0, 0, dp(8)) })
        if (entry.description.isNotEmpty()) body.addView(text(entry.description, 14f, palette.text).apply { setTextIsSelectable(true) })
        if (entry.tags.isNotEmpty()) body.addView(text(entry.tags.joinToString("  ·  "), 12f, palette.muted).apply { setPadding(0, dp(6), 0, 0) })
        if (entry.stale) {
            body.addView(text("This plugin's repository could not be read at the last check, so what is shown may be out of date.", 13f, palette.accent).apply { setPadding(0, dp(10), 0, 0) })
        }

        body.addView(text("ABOUT", 12f, palette.accent, bold = true).apply { setPadding(0, dp(18), 0, dp(4)); letterSpacing = 0.1f })
        for (page in AboutPage.values()) {
            val button = Button(activity).apply {
                text = page.title
                textSize = 14f
                AppTheme.button(activity, this, palette, primary = false)
                setOnClickListener { activity.startActivity(PluginAboutActivity.intentFor(activity, page, entry.name, entry.repo.slug, entry.tag)) }
            }
            body.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(3), 0, dp(3)) })
        }

        body.addView(text("ASKS FOR", 12f, palette.accent, bold = true).apply { setPadding(0, dp(18), 0, dp(4)); letterSpacing = 0.1f })
        body.addView(text(entry.permissionSummary(), 13f, palette.text))
        for (line in entry.permissionLines(titles)) {
            body.addView(text("•  ${line.text}", 13f, if (line.strong) palette.text else palette.muted, bold = line.strong).apply { setPadding(dp(4), dp(2), 0, 0) })
        }
        if (entry.builds) body.addView(text("It is built on this device from its source with a command you see in the review.", 12f, palette.muted).apply { setPadding(0, dp(6), 0, 0) })
        body.addView(text("This is only a summary. The review before installing lists every permission and warning.", 12f, palette.muted).apply { setPadding(0, dp(6), 0, dp(10)) })

        val install = Button(activity).apply {
            text = "Review and install"
            textSize = 14f
            AppTheme.button(activity, this, palette, primary = true)
            setOnClickListener { onInstall(entry, null) }
        }
        body.addView(install, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))

        body.addView(text("VERSIONS", 12f, palette.accent, bold = true).apply { setPadding(0, dp(18), 0, dp(4)); letterSpacing = 0.1f })
        val list = versions
        when {
            versionsProblem != null -> body.addView(text(versionsProblem.orEmpty(), 13f, palette.muted))
            list == null -> body.addView(text("Looking for versions…", 13f, palette.muted))
            list.isEmpty() -> body.addView(text("The registry lists no releases or tags for it.", 13f, palette.muted))
            else -> {
                for (v in list) {
                    val label = (listOf(v.tag) + v.marks(entry.tag)).joinToString("  ·  ")
                    val rowView = text(label, 14f, palette.text).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(12), 0, dp(12), 0)
                        background = AppTheme.pressable(activity, palette.key, palette.ripple, 10f, palette.outline)
                        setOnClickListener { onInstall(entry, v.tag) }
                    }
                    body.addView(rowView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { setMargins(0, dp(3), 0, dp(3)) })
                }
                body.addView(text("Choosing an older version keeps the plugin there until you say otherwise on its page.", 12f, palette.muted).apply { setPadding(0, dp(4), 0, 0) })
            }
        }
    }
}
