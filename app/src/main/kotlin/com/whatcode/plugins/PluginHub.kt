package com.whatcode.plugins

import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import com.whatcode.plugins.api.ActiveFile
import com.whatcode.plugins.api.ApiError
import com.whatcode.plugins.api.TerminalSurface
import com.whatcode.remote.SecretLock
import com.whatcode.remote.KeystoreLock
import com.whatcode.plugins.api.NotifySurface
import com.whatcode.plugins.api.GitSurface
import com.whatcode.plugins.api.ClipboardSurface
import com.whatcode.plugins.api.ApiResult
import com.whatcode.plugins.api.AppSettingsStore
import com.whatcode.plugins.api.EditorSurface
import com.whatcode.plugins.api.EditorWatch
import com.whatcode.plugins.api.NavigateSurface
import com.whatcode.plugins.api.PluginApp
import com.whatcode.plugins.api.PluginDialog
import com.whatcode.plugins.runtime.HookClock
import com.whatcode.plugins.runtime.NativeJsEngine
import com.whatcode.plugins.runtime.PluginLogs
import com.whatcode.plugins.runtime.PluginRunner
import com.whatcode.settings.SavedAppSettings
import com.whatcode.ui.AppTheme
import java.io.File

/** Where the plugins of this installation are kept. The folder belongs to the app; a plugin never gets a path into it. */
object PluginHub {

    fun store(context: Context): PluginStore = PluginStore(File(context.applicationContext.filesDir, "plugins"))

    /** The logs of every plugin, for as long as the app runs. */
    val logs = PluginLogs()

    /** The screen with the editor, while there is one. */
    @Volatile
    var screen: PluginApp? = null

    /** A plugin's own screen in front of the editor's, where a question has to be asked to be seen. */
    @Volatile
    var overlay: PluginApp? = null

    private var runner: PluginRunner? = null

    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** Set by the editor's screen while it is in front, to put in force what a plugin changed in the app's settings. */
    var settingsChanged: (() -> Unit)? = null

    private val applySettings = Runnable { settingsChanged?.invoke() }

    @Volatile
    private var appSettings: AppSettingsStore? = null

    /** A backup or the sync file put other data in place; running plugins are told. Safe to call from any thread. */
    fun dataRestored(plugins: Collection<String>) {
        if (plugins.isEmpty()) return
        main.post { plugins.forEach { runner?.configChanged(it) } }
    }

    /** What was last seen of the editor. It outlives the screen, so that a screen built again reports only what changed. */
    val watch = EditorWatch { runner?.editorEvent(it) }

    private val lock by lazy { KeystoreLock() }

    @Volatile
    private var notify: NotifySurface? = null

    @Volatile
    private var terminalSurface: TerminalSurface? = null

    private val app = object : PluginApp {
        override fun activeFile(reply: (ActiveFile?) -> Unit) {
            val s = screen
            if (s == null) reply(null) else s.activeFile(reply)
        }

        override fun editor(work: (EditorSurface?) -> Unit) {
            val s = screen
            if (s == null) work(null) else s.editor(work)
        }

        override fun navigate(work: (NavigateSurface?) -> Unit) {
            val s = screen
            if (s == null) work(null) else s.navigate(work)
        }

        override fun clipboard(work: (ClipboardSurface?) -> Unit) {
            val s = overlay ?: screen
            if (s == null) work(null) else s.clipboard(work)
        }

        override fun git(): GitSurface = PluginGit

        override fun terminal(): TerminalSurface? = terminalSurface

        override fun secretLock(): SecretLock = lock

        override fun notifications(): NotifySurface? = notify

        override fun appSettings(): AppSettingsStore? = this@PluginHub.appSettings

        override fun projectFolder(reply: (String?) -> Unit) {
            val s = screen
            if (s == null) reply(null) else s.projectFolder(reply)
        }

        override fun dialog(plugin: PluginManifest, dialog: PluginDialog, reply: (ApiResult) -> Unit) {
            val s = overlay ?: screen
            if (s == null) reply(ApiResult.Err(ApiError.UNAVAILABLE, "There is no screen to show that on."))
            else s.dialog(plugin, dialog, reply)
        }

        override fun askFirstUse(plugin: PluginManifest, permission: DeclaredPermission, reply: (Boolean?) -> Unit) {
            val s = overlay ?: screen
            if (s == null) reply(null) else s.askFirstUse(plugin, permission, reply)
        }
    }

    private val clock = object : HookClock {
        private val handler = Handler(Looper.getMainLooper())

        override fun post(block: () -> Unit) {
            handler.post(block)
        }

        override fun later(ms: Long, block: () -> Unit): () -> Unit {
            val task = Runnable(block)
            handler.postDelayed(task, ms)
            return { handler.removeCallbacks(task) }
        }
    }

    /** The one runner of this process. Call it from the screen's thread only. */
    fun runner(context: Context): PluginRunner = runner ?: context.applicationContext.let { c ->
        // Many writes in a row are put in force once.
        appSettings = SavedAppSettings(c) {
            main.removeCallbacks(applySettings)
            main.postDelayed(applySettings, 300)
        }
        terminalSurface = PluginTerminal(c)
        notify = PluginNotify(c) { ((overlay ?: screen) as? PluginScreenBridge)?.askNotifications() }
        PluginRunner(
            store(c),
            prelude = { c.assets.open("plugins/prelude.js").bufferedReader().use { it.readText() } },
            factory = NativeJsEngine,
            app = app,
            logs = logs,
            clock = clock,
            synced = { PluginContributions.refresh(it) },
            caps = { savedCaps(c) },
        ).also {
            it.surfaces.sink = PluginScreens
            runner = it
        }
    }
}

/**
 * The views of the plugin screens: a card for each permission, and the banner for the strong warnings. They look the
 * same on the install review and on the plugin's own page, so a person learns one picture.
 */
object PluginUi {

    /** The colour of the strong warnings: dark red on light themes, a light red on dark ones. */
    fun danger(p: AppTheme.Palette): Int = if (p.isLight) 0xFFB3261E.toInt() else 0xFFFFB4AB.toInt()

    private fun dangerFill(p: AppTheme.Palette): Int = if (p.isLight) 0xFFFDECEA.toInt() else 0xFF3B1A18.toInt()

    private fun dp(context: Context, v: Int) = (v * context.resources.displayMetrics.density).toInt()

    private fun text(context: Context, p: AppTheme.Palette, value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    /** The banner at the top of a review that has strong warnings, with the names of the permissions that cause it. */
    fun warningBanner(context: Context, p: AppTheme.Palette, heading: String, items: List<String>): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = AppTheme.rounded(context, dangerFill(p), 14f, danger(p), 2f)
            setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
        }
        box.addView(text(context, p, "⚠ $heading", 16f, danger(p), bold = true))
        for (item in items) {
            box.addView(text(context, p, "• $item", 14f, p.text).apply { setPadding(0, dp(context, 6), 0, 0) })
        }
        return box
    }

    /**
     * A card for one permission: what it lets the plugin do, why the developer says it is needed, and the strong
     * warning in red with a red frame. [firstUse] adds a line that says the person will be asked again on first use.
     * [switch] is added at the bottom for a slack permission.
     */
    fun permissionCard(context: Context, p: AppTheme.Palette, line: ReviewLine, firstUse: Boolean, switch: Switch?): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background =
                if (line.strong) AppTheme.rounded(context, dangerFill(p), 14f, danger(p), 2f)
                else AppTheme.card(context, p, 14f)
            setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
        }
        if (line.strong) card.addView(text(context, p, "STRONG WARNING", 11f, danger(p), bold = true).apply { letterSpacing = 0.1f })
        card.addView(text(context, p, line.title, 16f, p.text, bold = true))
        card.addView(text(context, p, line.description, 14f, p.text).apply { setPadding(0, dp(context, 4), 0, 0) })
        card.addView(text(context, p, "Why: ${line.reason}", 13f, p.muted).apply { setPadding(0, dp(context, 4), 0, 0) })
        line.warning?.let { w ->
            card.addView(text(context, p, "⚠ $w", 14f, danger(p), bold = true).apply { setPadding(0, dp(context, 8), 0, 0) })
        }
        line.riskyNote?.let { card.addView(text(context, p, it, 13f, p.muted).apply { setPadding(0, dp(context, 8), 0, 0) }) }
        if (firstUse) {
            card.addView(text(context, p, "You are asked again the first time the plugin uses it.", 13f, p.muted).apply { setPadding(0, dp(context, 6), 0, 0) })
        }
        if (switch != null) {
            card.addView(
                switch,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(context, 10) },
            )
        }
        card.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(0, 0, 0, dp(context, 10))
        }
        card.gravity = Gravity.START
        return card
    }
}
