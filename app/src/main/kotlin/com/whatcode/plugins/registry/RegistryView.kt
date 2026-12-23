package com.whatcode.plugins.registry

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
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
import com.whatcode.ui.Loading
import com.whatcode.ui.PluginTile
import java.io.IOException

/** The registry the app searches, kept while the app runs so that what it has read is not read again. */
object RegistryHub {
    val client: RegistryClient by lazy { RegistryClient(HttpsRegistry(RepoClient(HttpsWeb))) }
}

/**
 * Searching the public plugin registry, for the Plugins screen and for the sidebar: a search field, the plugins that
 * match with what each asks for, and one plugin opened with its versions. Nothing is read until Search or Browse is
 * pressed (or, on the Plugins screen, until its Explore tab is opened: see [browseOnce]). Choosing Install or a version
 * only hands over to [onInstall], which opens the same download and permission review as every other way of getting a
 * plugin; this view installs nothing. It has no scroll of its own: put it in one. What was found stays while it is off
 * screen.
 *
 * [roomy] is for a screen of its own: a search bar in one piece, rows with a tile, and a plugin opened as a header, one
 * install button and cards for what it asks for and its versions. Without it the layout is the narrow one of the sidebar.
 */
class RegistryView(
    private val activity: Activity,
    private val palette: AppTheme.Palette,
    private val client: RegistryClient = RegistryHub.client,
    private val roomy: Boolean = false,
    private val onInstall: (RegistryEntry, String?) -> Unit,
) {
    val view = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    private val ui = Handler(Looper.getMainLooper())
    private val input = EditText(activity)
    private val status = TextView(activity)
    private val spinner = Loading.spinner(activity, palette).apply { visibility = View.GONE }

    /** [spinner] and [status] on one line. */
    private val statusLine = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val searchBar = LinearLayout(activity)
    private val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    private var results: RegistryResults? = null
    private var opened: RegistryEntry? = null
    private var versions: List<RegistryVersion>? = null
    private var versionsProblem: String? = null
    private var searchRun = 0
    private var versionsRun = 0

    /** Told when a plugin is opened or left, so the screen around can hide what belongs to the list. */
    var onNavigate: () -> Unit = {}

    /** True while one plugin is open instead of the list. */
    fun canGoBack(): Boolean = opened != null

    /** Leaves the open plugin for the list; false when the list is already showing. */
    fun goBack(): Boolean {
        if (!canGoBack()) return false
        close()
        return true
    }

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    private fun params(width: Int, height: Int, left: Int = 0, top: Int = 0, right: Int = 0, bottom: Int = 0) =
        LinearLayout.LayoutParams(width, height).apply { setMargins(dp(left), dp(top), dp(right), dp(bottom)) }

    private val fill = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

    init {
        input.apply {
            setHintTextColor(palette.muted)
            setTextColor(palette.text)
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEARCH) search(browse = false)
                action == EditorInfo.IME_ACTION_SEARCH
            }
        }
        if (roomy) buildRoomyHeader() else buildCompactHeader()
        view.addView(body, params(fill, wrap))
    }

    private fun buildCompactHeader() {
        val line = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        input.apply {
            hint = "Find plugins"
            background = AppTheme.rounded(activity, palette.background, 10f, palette.outline)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            textSize = 15f
        }
        line.addView(input, LinearLayout.LayoutParams(0, dp(48), 1f))
        val go = Button(activity).apply {
            text = "Search"
            textSize = 13f
            AppTheme.button(activity, this, palette, primary = true)
            setOnClickListener { search(browse = false) }
        }
        line.addView(go, params(wrap, dp(48), left = 8))
        view.addView(line, params(fill, wrap))

        val browse = text("Browse the list", 13f, palette.accent).apply {
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(48)
            contentDescription = "Browse the plugin list without searching"
            setOnClickListener { search(browse = true) }
        }
        view.addView(browse, params(fill, wrap))
        status.apply {
            text = "Nothing is read until you press Search."
            textSize = 12f
            setTextColor(palette.muted)
        }
        statusLine.setPadding(0, 0, 0, dp(6))
        addStatusLine()
    }

    /** One rounded bar that holds the field and its Search, with the count of what was found under it. */
    private fun buildRoomyHeader() {
        searchBar.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = AppTheme.rounded(activity, palette.surface, 14f, palette.outline)
            setPadding(dp(16), 0, dp(4), 0)
        }
        input.apply {
            hint = "Search plugins"
            background = null
            setPadding(0, 0, 0, 0)
            textSize = 16f
        }
        searchBar.addView(input, LinearLayout.LayoutParams(0, dp(52), 1f))
        val go = text("Search", 14f, palette.accent, bold = true).apply {
            gravity = Gravity.CENTER
            minWidth = dp(76)
            minHeight = dp(48)
            isClickable = true
            isFocusable = true
            background = AppTheme.pressable(activity, 0, palette.ripple, 10f)
            contentDescription = "Search the plugin list. Leave the field empty to see all of it."
            setOnClickListener { search(browse = false) }
        }
        searchBar.addView(go, LinearLayout.LayoutParams(wrap, dp(48)))
        view.addView(searchBar, params(fill, wrap))
        status.apply {
            textSize = 13f
            setTextColor(palette.muted)
        }
        statusLine.setPadding(dp(4), dp(16), 0, dp(8))
        addStatusLine()
    }

    private fun addStatusLine() {
        statusLine.addView(spinner, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) })
        statusLine.addView(status, LinearLayout.LayoutParams(0, wrap, 1f))
        view.addView(statusLine, params(fill, wrap))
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

    /** Lists the plugins the first time the view is shown, for a screen where opening it is already the request. */
    fun browseOnce() {
        if (searchRun == 0) search(browse = true)
    }

    private fun search(browse: Boolean) {
        val query = input.text.toString().trim()
        // On a screen of its own an empty search is a request for the whole list.
        val all = browse || (roomy && query.isEmpty())
        if (!all && RegistryText.tokenize(query).isEmpty()) {
            status.text = "Type at least two letters or digits."
            return
        }
        hideKeyboard()
        val run = ++searchRun
        opened = null
        status.text = "Looking…"
        spinner.visibility = View.VISIBLE
        background({ if (all) client.browse() else client.search(query) }) { found, error ->
            if (run != searchRun) return@background
            spinner.visibility = View.GONE
            results = found
            status.text = when {
                error != null -> error
                found == null || found.entries.isEmpty() -> if (all) "No plugins are listed yet." else "No plugin matches. Try other words."
                else -> {
                    val n = found.entries.size
                    (if (n == 1) "1 plugin" else "$n plugins") + (if (roomy && !all) " found" else "") + "." +
                        if (found.truncated) " There are more: add words to narrow the list." else ""
                }
            }
            render()
        }
    }

    private fun render() {
        body.removeAllViews()
        val entry = opened
        if (roomy) {
            val listing = if (entry == null) View.VISIBLE else View.GONE
            searchBar.visibility = listing
            statusLine.visibility = listing
        }
        if (entry != null) {
            if (roomy) roomyDetail(entry) else detail(entry)
            return
        }
        val found = results ?: return
        found.entries.forEach { body.addView(if (roomy) roomyRow(it) else row(it)) }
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

    /** A plugin in the list of a screen of its own: its tile, its name and what it is, and a chevron. */
    private fun roomyRow(entry: RegistryEntry): LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        minimumHeight = dp(72)
        setPadding(dp(14), dp(14), dp(8), dp(14))
        background = AppTheme.pressable(activity, palette.surface, palette.ripple, 16f, palette.outline)
        contentDescription = "${entry.name}. ${entry.permissionSummary()}"
        isClickable = true
        isFocusable = true
        setOnClickListener { open(entry) }

        addView(PluginTile.of(activity, palette, entry.name), params(dp(44), dp(44), right = 14))
        val labels = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        labels.addView(text(entry.name, 16f, palette.text, bold = true))
        labels.addView(text(entry.byline(), 12f, palette.muted).apply { setPadding(0, dp(1), 0, 0) })
        if (entry.description.isNotEmpty()) {
            labels.addView(text(entry.description, 13f, palette.text).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(6), 0, 0)
            })
        }
        val facts = listOfNotNull(entry.permissionSummary(), "not checked lately".takeIf { entry.stale })
        labels.addView(text(facts.joinToString(" · "), 12f, if (entry.strongCount > 0 || entry.stale) palette.accent else palette.muted).apply { setPadding(0, dp(6), 0, 0) })
        addView(labels, LinearLayout.LayoutParams(0, wrap, 1f))
        addView(text("›", 24f, palette.muted).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(28), dp(44)))
        layoutParams = params(fill, wrap, bottom = 10)
    }

    private fun open(entry: RegistryEntry) {
        opened = entry
        versions = null
        versionsProblem = null
        val run = ++versionsRun
        render()
        onNavigate()
        background({ client.versions(entry) }) { found, error ->
            if (run != versionsRun) return@background
            versions = found
            versionsProblem = error
            if (opened == entry) render()
        }
    }

    private fun close() {
        opened = null
        versionsRun++
        render()
        onNavigate()
    }

    private fun detail(entry: RegistryEntry) {
        val titles = results?.permissionTitles.orEmpty()
        val back = text("‹  Back to the list", 14f, palette.accent).apply {
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(48)
            setOnClickListener { close() }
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
            body.addView(button, params(fill, dp(48), top = 3, bottom = 3))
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
        body.addView(install, params(fill, dp(48)))

        body.addView(text("VERSIONS", 12f, palette.accent, bold = true).apply { setPadding(0, dp(18), 0, dp(4)); letterSpacing = 0.1f })
        val list = versions
        when {
            versionsProblem != null -> body.addView(text(versionsProblem.orEmpty(), 13f, palette.muted))
            list == null -> body.addView(Loading.row(activity, palette, "Looking for versions…"))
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
                    body.addView(rowView, params(fill, dp(48), top = 3, bottom = 3))
                }
                body.addView(text("Choosing an older version keeps the plugin there until you say otherwise on its page.", 12f, palette.muted).apply { setPadding(0, dp(4), 0, 0) })
            }
        }
    }

    /** A small heading over a card, in the look of the headings of the settings pages. */
    private fun heading(label: String) = text(label, 12f, palette.muted, bold = true).apply {
        letterSpacing = 0.12f
        setPadding(dp(4), dp(24), 0, dp(9))
    }

    /** Rows in one rounded card with a thin line between them. */
    private fun card(rows: List<View>): View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = AppTheme.card(activity, palette, 16f)
        clipToOutline = true
        rows.forEachIndexed { i, row ->
            if (i > 0) addView(View(activity).apply { setBackgroundColor(palette.outline) }, params(fill, 1, left = 16))
            addView(row)
        }
    }

    /** A row of a card that opens something: [label], what is said after it in grey, and a chevron. */
    private fun link(label: String, note: String? = null, onClick: () -> Unit): View = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(52)
        setPadding(dp(16), 0, dp(8), 0)
        background = AppTheme.pressable(activity, 0, palette.ripple, 0f)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
        addView(text(label, 15f, palette.text), LinearLayout.LayoutParams(0, wrap, 1f))
        if (note != null) addView(text(note, 12f, palette.muted).apply { setPadding(dp(8), 0, 0, 0) })
        addView(text("›", 24f, palette.muted).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(28), dp(48)))
    }

    /** A plugin opened on a screen of its own: who it is, the one button that installs it, then cards. */
    private fun roomyDetail(entry: RegistryEntry) {
        val titles = results?.permissionTitles.orEmpty()
        body.addView(text("‹  All plugins", 14f, palette.accent, bold = true).apply {
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(48)
            setOnClickListener { close() }
        })

        val head = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(PluginTile.of(activity, palette, entry.name, 56), params(dp(56), dp(56), right = 16))
        val who = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        who.addView(text(entry.name, 22f, palette.text, bold = true))
        who.addView(text(entry.byline(), 13f, palette.muted).apply { setPadding(0, dp(2), 0, 0) })
        head.addView(who, LinearLayout.LayoutParams(0, wrap, 1f))
        body.addView(head, params(fill, wrap, top = 4, bottom = 12))

        if (entry.description.isNotEmpty()) body.addView(text(entry.description, 15f, palette.text).apply { setTextIsSelectable(true); setLineSpacing(0f, 1.1f) })
        if (entry.tags.isNotEmpty()) body.addView(text(entry.tags.joinToString("  ·  "), 12f, palette.muted).apply { setPadding(0, dp(8), 0, 0) })
        if (entry.stale) {
            body.addView(text("This plugin's repository could not be read at the last check, so what is shown may be out of date.", 13f, palette.accent).apply { setPadding(0, dp(10), 0, 0) })
        }

        val install = Button(activity).apply {
            text = "Review and install"
            textSize = 15f
            AppTheme.button(activity, this, palette, primary = true)
            setOnClickListener { onInstall(entry, null) }
        }
        body.addView(install, params(fill, dp(52), top = 18))
        body.addView(text("Nothing is installed until you have seen the review of every permission and warning.", 12f, palette.muted).apply { setPadding(dp(4), dp(8), dp(4), 0) })

        body.addView(heading("ASKS FOR"))
        val asks = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        asks.addView(text(entry.permissionSummary(), 14f, palette.text, bold = true))
        for (line in entry.permissionLines(titles)) {
            asks.addView(text("•  ${line.text}", 13f, if (line.strong) palette.text else palette.muted, bold = line.strong).apply { setPadding(dp(4), dp(6), 0, 0) })
        }
        if (entry.builds) asks.addView(text("It is built on this device from its source with a command you see in the review.", 12f, palette.muted).apply { setPadding(0, dp(10), 0, 0) })
        body.addView(card(listOf(asks)))

        body.addView(heading("ABOUT"))
        body.addView(card(AboutPage.values().map { page ->
            link(page.title) { activity.startActivity(PluginAboutActivity.intentFor(activity, page, entry.name, entry.repo.slug, entry.tag)) }
        }))

        body.addView(heading("VERSIONS"))
        val list = versions
        when {
            versionsProblem != null -> body.addView(text(versionsProblem.orEmpty(), 13f, palette.muted).apply { setPadding(dp(4), 0, 0, 0) })
            list == null -> body.addView(Loading.row(activity, palette, "Looking for versions…"))
            list.isEmpty() -> body.addView(text("The registry lists no releases or tags for it.", 13f, palette.muted).apply { setPadding(dp(4), 0, 0, 0) })
            else -> {
                body.addView(card(list.map { v -> link(v.tag, v.marks(entry.tag).joinToString(" · ").ifEmpty { null }) { onInstall(entry, v.tag) } }))
                body.addView(text("Choosing an older version keeps the plugin there until you say otherwise on its page.", 12f, palette.muted).apply { setPadding(dp(4), dp(8), 0, 0) })
            }
        }
    }
}
