package com.whatcode.run

import android.annotation.SuppressLint
import android.app.Activity
import com.whatcode.processes.AppProcesses
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.text.Editable
import android.text.style.ForegroundColorSpan
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons
import com.whatcode.settings.EditorSettings
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import kotlin.math.abs

/**
 * The in-app web view that Run opens: a page of the open folder (served on this phone by a [StaticServer], so its own
 * styles, scripts and images load) or the address of a program running in the terminal (a dev server). JavaScript
 * and page storage are on, as in a browser. Pages on this phone stay here; links to other sites open in the browser.
 * The page's console messages are kept, and the top bar shows how many errors there were. The console also has an input
 * line that runs what you type in the page ([ConsoleScript]) and shows the result as a row that opens when tapped
 * ([ConsoleLog]); the lines typed can be gone through again with the arrows or a swipe ([ConsoleHistory]).
 */
class WebViewActivity : Activity() {

    private lateinit var palette: AppTheme.Palette
    private lateinit var web: WebView
    private lateinit var titleView: TextView
    private lateinit var addressView: TextView
    private lateinit var progress: ProgressBar
    private lateinit var errorBadge: TextView
    private lateinit var errorView: LinearLayout
    private lateinit var errorText: TextView
    private lateinit var consoleBox: LinearLayout
    private lateinit var consoleText: TextView
    private lateinit var consoleScroll: ScrollView

    private var server: StaticServer? = null
    /** Takes the server off the Processes list. */
    private var unlist: (() -> Unit)? = null
    private var startUrl = ""
    private var failed: String? = null
    private var errors = 0
    private val consoleLog = ConsoleLog()
    private lateinit var consoleInput: EditText
    private lateinit var history: ConsoleHistory
    private lateinit var historyStore: ConsoleHistoryStore
    private var keepHistory = false
    private val handler = Handler(Looper.getMainLooper())
    private var lineCount = 0
    private var settingInput = false
    private var renderQueued = false

    /** The rows now on screen and where each starts in the text, to find the row that a tap lands on. */
    private var rowLines: List<ConsoleLog.Line> = emptyList()
    private var rowStarts = IntArray(0)

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppTheme.applyWindow(this)
        palette = AppTheme.palette(this)
        keepHistory = EditorSettings(this).consoleHistory
        historyStore = ConsoleHistoryStore(this)
        history = if (keepHistory) historyStore.load() else ConsoleHistory()

        startUrl = intent.getStringExtra(EXTRA_URL) ?: startSite() ?: run {
            finish()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.surface)
        }
        root.addView(topBar(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(palette.accent)
            visibility = View.INVISIBLE
        }
        root.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)))

        val middle = FrameLayout(this)
        web = WebView(this).apply {
            // Pages are made for a white page, as in a browser; a dark one would hide black text.
            setBackgroundColor(Color.WHITE)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mediaPlaybackRequiresUserGesture = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            webViewClient = Client()
            webChromeClient = Chrome()
        }
        middle.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        middle.addView(buildErrorView(), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(middle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(buildConsole(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(270)))

        AppTheme.fitSystemBars(root)
        setContentView(root)
        titleView.text = intent.getStringExtra(EXTRA_TITLE) ?: "Web view"
        addressView.text = startUrl
        web.loadUrl(startUrl)
    }

    /** Starts the server for a page of a folder and returns the page's address, or null when the folder is gone. */
    private fun startSite(): String? {
        val root = intent.getStringExtra(EXTRA_ROOT) ?: return null
        val page = intent.getStringExtra(EXTRA_PATH).orEmpty()
        val token = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val s = try {
            StaticServer(File(root), token)
        } catch (e: IOException) {
            Toast.makeText(this, "Could not start the page: ${e.message}", Toast.LENGTH_LONG).show()
            return null
        }
        server = s
        unlist = AppProcesses.preview(this, root, s.port) { runOnUiThread { s.close(); if (!isFinishing) finish() } }
        val origin = "http://127.0.0.1:${s.port}"
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setCookie(origin, "${StaticServer.COOKIE}=$token; path=/")
            flush()
        }
        return "$origin/" + page.split('/').joinToString("/") { Uri.encode(it) }
    }

    // ------------------------------------------------------------------ the parts of the screen

    private fun topBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        bar.addView(Icons.button(this, Icon.CLOSE, "Close", palette.text) { finish() }, LinearLayout.LayoutParams(dp(42), dp(42)))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleView = TextView(this).apply {
            setTextColor(palette.text)
            textSize = 15f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        addressView = TextView(this).apply {
            setTextColor(palette.muted)
            textSize = 11f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        col.addView(titleView)
        col.addView(addressView)
        bar.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
        errorBadge = TextView(this).apply {
            setTextColor(palette.text)
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(dp(10), 0, dp(10), 0)
            background = AppTheme.rounded(this@WebViewActivity, 0xFFB3261E.toInt(), 12f)
            visibility = View.GONE
            contentDescription = "Console errors"
            setOnClickListener { showConsole(true) }
        }
        bar.addView(errorBadge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(26)).apply { marginEnd = dp(4) })
        bar.addView(
            TextView(this).apply {
                text = "\u21BB"
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(palette.text)
                contentDescription = "Reload"
                background = AppTheme.pressable(this@WebViewActivity, palette.surface, palette.ripple, 12f)
                setOnClickListener { reload() }
            },
            LinearLayout.LayoutParams(dp(42), dp(42)),
        )
        val more = TextView(this).apply {
            text = "\u22EE"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(palette.text)
            contentDescription = "Menu"
            background = AppTheme.pressable(this@WebViewActivity, palette.surface, palette.ripple, 12f)
        }
        more.setOnClickListener { menu(more) }
        bar.addView(more, LinearLayout.LayoutParams(dp(42), dp(42)))
        return bar
    }

    private fun menu(anchor: View) {
        val popup = AppTheme.popup(this, anchor, Gravity.END)
        popup.menu.add(0, 1, 0, if (errors > 0) "Console ($errors errors)" else "Console")
        popup.menu.add(0, 2, 1, "Open in browser")
        popup.menu.add(0, 3, 2, "Copy address")
        popup.menu.add(0, 4, 3, "Back to the first page")
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> showConsole(consoleBox.visibility != View.VISIBLE)
                2 -> openOutside(Uri.parse(web.url ?: startUrl), local = true)
                3 -> {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Address", web.url ?: startUrl))
                    toast("Address copied")
                }
                4 -> web.loadUrl(startUrl)
            }
            true
        }
        popup.show()
    }

    private fun buildErrorView(): View {
        errorView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(palette.background)
            setPadding(dp(28), dp(28), dp(28), dp(28))
            visibility = View.GONE
        }
        errorText = TextView(this).apply {
            setTextColor(palette.text)
            textSize = 15f
            gravity = Gravity.CENTER
        }
        errorView.addView(errorText)
        errorView.addView(
            TextView(this).apply {
                text = "Try again"
                setTextColor(palette.accent)
                textSize = 15f
                gravity = Gravity.CENTER
                background = AppTheme.rounded(this@WebViewActivity, palette.accentSoft, 14f)
                setOnClickListener { reload() }
            },
            LinearLayout.LayoutParams(dp(160), dp(44)).apply { topMargin = dp(20) },
        )
        return errorView
    }

    private fun buildConsole(): View {
        consoleBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            visibility = View.GONE
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(12), 0, dp(4), 0)
        }
        head.addView(
            TextView(this).apply {
                text = "Console"
                setTextColor(palette.text)
                textSize = 13f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        head.addView(
            TextView(this).apply {
                text = "Copy result"
                setTextColor(palette.accent)
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(12), 0, dp(12), 0)
                setOnClickListener {
                    val text = consoleLog.lastResultText()
                    if (text == null) {
                        toast("No result to copy yet")
                    } else {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Console result", text))
                        toast("Result copied")
                    }
                }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)),
        )
        head.addView(
            TextView(this).apply {
                text = "Clear"
                setTextColor(palette.accent)
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(12), 0, dp(12), 0)
                setOnClickListener {
                    consoleLog.clear()
                    errors = 0
                    showLog()
                }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)),
        )
        head.addView(Icons.button(this, Icon.CLOSE, "Hide the console", palette.muted) { showConsole(false) }, LinearLayout.LayoutParams(dp(36), dp(36)))
        consoleBox.addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        consoleText = TextView(this).apply {
            setTextColor(palette.text)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        // A tap on a result opens or closes it. The touch is only watched, never taken, so selecting and copying work as before.
        val taps = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean = tapAt(e)
        })
        consoleText.setOnTouchListener { _, ev ->
            taps.onTouchEvent(ev)
            false
        }
        consoleScroll = ScrollView(this).apply { addView(consoleText) }
        consoleBox.addView(consoleScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        consoleBox.addView(buildInput(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return consoleBox
    }

    /** The line under the log: the arrows, the text field and Run. */
    private fun buildInput(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }
        bar.addView(Icons.button(this, Icon.UP, "Earlier line", palette.muted) { recall(back = true) }, LinearLayout.LayoutParams(dp(36), dp(40)))
        bar.addView(Icons.button(this, Icon.DOWN, "Later line", palette.muted) { recall(back = false) }, LinearLayout.LayoutParams(dp(36), dp(40)))
        consoleInput = EditText(this).apply {
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            hint = "Run JavaScript"
            textSize = 13f
            typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            maxLines = 1
            background = AppTheme.rounded(this@WebViewActivity, palette.background, 10f, palette.outline)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEND) {
                    runInput()
                    true
                } else {
                    false
                }
            }
            // Editing a line that was brought back makes it a new line, so the next step starts from the newest again.
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (!settingInput && history.browsing) history.stopBrowsing()
                }
            })
        }
        // A swipe up or down on the field does what the arrows do; the touch is only watched, so typing is unchanged.
        val swipes = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (e1 == null) return false
                val dy = e2.y - e1.y
                val dx = e2.x - e1.x
                if (abs(dy) < dp(28) || abs(dy) < 2 * abs(dx)) return false
                recall(back = dy < 0)
                return true
            }
        })
        consoleInput.setOnTouchListener { _, ev ->
            swipes.onTouchEvent(ev)
            false
        }
        bar.addView(consoleInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(2); marginEnd = dp(4) })
        bar.addView(
            TextView(this).apply {
                text = "Run"
                setTextColor(palette.onAccent)
                textSize = 13f
                gravity = Gravity.CENTER
                background = AppTheme.rounded(this@WebViewActivity, palette.accent, 10f)
                setOnClickListener { runInput() }
            },
            LinearLayout.LayoutParams(dp(52), dp(36)),
        )
        return bar
    }

    // ------------------------------------------------------------------ typing a line

    /** Brings back an earlier line ([back]) or a later one, as the up and down keys of a terminal do. */
    private fun recall(back: Boolean) {
        val line = if (back) history.previous(consoleInput.text.toString()) else history.next()
        if (line != null) setInput(line)
    }

    private fun setInput(text: String) {
        settingInput = true
        consoleInput.setText(text)
        consoleInput.setSelection(text.length)
        settingInput = false
    }

    /** Runs the line in the page. A promise is asked about every [ConsoleScript.POLL_MS] until it settles. */
    private fun runInput() {
        val code = consoleInput.text.toString()
        if (code.isBlank()) return
        setInput("")
        history.add(code)
        if (keepHistory) historyStore.save(history)
        consoleLog.addInput(code)
        val id = ++lineCount
        web.evaluateJavascript(ConsoleScript.start(id, code)) { raw -> answered(id, null, raw, SystemClock.uptimeMillis()) }
        showLog()
    }

    /** What the page said for line [id]; [entry] is the place in the log kept for it once it is known to be waiting. */
    private fun answered(id: Int, entry: Int?, raw: String?, since: Long) {
        if (isDestroyed) return
        when (val step = ConsoleScript.decode(raw)) {
            is ConsoleScript.Step.Done -> if (entry == null) consoleLog.addResult(step.outcome) else consoleLog.settle(entry, step.outcome)
            ConsoleScript.Step.Gone -> {
                val outcome = ConsoleOutcome.error(
                    "Error",
                    if (entry == null) "The page did not answer." else "The page was reloaded before the promise settled.",
                )
                if (entry == null) consoleLog.addResult(outcome) else consoleLog.settle(entry, outcome)
            }
            ConsoleScript.Step.Pending -> {
                val place = entry ?: consoleLog.addWaiting()
                when {
                    SystemClock.uptimeMillis() - since >= ConsoleScript.TIMEOUT_SECONDS * 1000L -> {
                        web.evaluateJavascript(ConsoleScript.drop(id), null)
                        consoleLog.settle(place, ConsoleOutcome.stillPending(ConsoleScript.TIMEOUT_SECONDS))
                    }
                    // Cleared in the meantime: nobody is waiting for it any more.
                    !consoleLog.isWaiting(place) -> web.evaluateJavascript(ConsoleScript.drop(id), null)
                    else -> handler.postDelayed({
                        if (!isDestroyed) web.evaluateJavascript(ConsoleScript.poll(id)) { r -> answered(id, place, r, since) }
                    }, ConsoleScript.POLL_MS)
                }
            }
        }
        showLog()
    }

    /** Opens or closes the result row that the tap [e] landed on. */
    private fun tapAt(e: MotionEvent): Boolean {
        val layout = consoleText.layout ?: return false
        if (rowLines.isEmpty()) return false
        val x = e.x - consoleText.totalPaddingLeft + consoleText.scrollX
        val y = e.y - consoleText.totalPaddingTop + consoleText.scrollY
        if (y < 0 || y > layout.height) return false
        val offset = layout.getOffsetForHorizontal(layout.getLineForVertical(y.toInt()), x)
        var i = java.util.Arrays.binarySearch(rowStarts, offset)
        if (i < 0) i = -i - 2
        val row = rowLines.getOrNull(i) ?: return false
        if (!row.expandable || !consoleLog.toggle(row.entry, row.row)) return false
        val keep = consoleScroll.scrollY
        showLog(scroll = false)
        consoleScroll.post { consoleScroll.scrollTo(0, keep) }
        return true
    }

    private fun color(style: ConsoleLog.Style): Int? {
        val light = palette.isLight
        return when (style) {
            ConsoleLog.Style.PLAIN, ConsoleLog.Style.CLASS -> null
            ConsoleLog.Style.MUTED -> palette.muted
            ConsoleLog.Style.INPUT, ConsoleLog.Style.KEY -> palette.accent
            ConsoleLog.Style.ERROR -> if (light) 0xFFB3261E.toInt() else 0xFFFF8A80.toInt()
            ConsoleLog.Style.STRING -> if (light) 0xFF1B7F3B.toInt() else 0xFF8FD18F.toInt()
            ConsoleLog.Style.NUMBER -> if (light) 0xFF1558D6.toInt() else 0xFF82B1FF.toInt()
            ConsoleLog.Style.KEYWORD -> if (light) 0xFF8E24AA.toInt() else 0xFFCE93D8.toInt()
            ConsoleLog.Style.FUNCTION -> if (light) 0xFF9A5B00.toInt() else 0xFFFFCC80.toInt()
        }
    }

    private fun showConsole(on: Boolean) {
        consoleBox.visibility = if (on) View.VISIBLE else View.GONE
        if (on) showLog()
    }

    /** Shows the log again after a change. Many messages in a row are drawn together, not one by one ([scheduleLog]). */
    private fun showLog(scroll: Boolean = true) {
        renderQueued = false
        handler.removeCallbacks(render)
        if (consoleBox.visibility == View.VISIBLE) {
            val lines = consoleLog.lines()
            if (lines.isEmpty()) {
                consoleText.text = "Nothing logged yet."
                rowLines = emptyList()
                rowStarts = IntArray(0)
            } else {
                val sb = SpannableStringBuilder()
                val starts = IntArray(lines.size)
                lines.forEachIndexed { i, line ->
                    starts[i] = sb.length
                    for (span in line.spans) {
                        val from = sb.length
                        sb.append(span.text)
                        color(span.style)?.let { sb.setSpan(ForegroundColorSpan(it), from, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                    }
                    sb.append('\n')
                }
                rowLines = lines
                rowStarts = starts
                consoleText.text = sb
            }
            if (scroll) consoleScroll.post { consoleScroll.fullScroll(View.FOCUS_DOWN) }
        }
        errorBadge.text = "\u26A0 $errors"
        errorBadge.visibility = if (errors > 0) View.VISIBLE else View.GONE
    }

    private val render = Runnable { showLog() }

    private fun scheduleLog() {
        if (renderQueued) return
        renderQueued = true
        handler.postDelayed(render, 80)
    }

    private fun reload() {
        failed = null
        errorView.visibility = View.GONE
        if (web.url.isNullOrEmpty() || web.url == "about:blank") web.loadUrl(startUrl) else web.reload()
    }

    // ------------------------------------------------------------------ the page

    /** True for an address on this phone: those pages stay in the web view. */
    private fun isLocal(u: Uri): Boolean = (u.scheme == "http" || u.scheme == "https") &&
        u.host?.lowercase() in setOf("localhost", "127.0.0.1", "[::1]", "::1")

    private fun openOutside(u: Uri, local: Boolean = false) {
        if (local && isLocal(u) && server != null) {
            toast("This page is served by WhatCode while this screen is open, so the browser cannot open it.")
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: Exception) {
            toast("No app can open this link")
        }
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            val u = request?.url ?: return true
            if (isLocal(u)) return false
            if (u.scheme == "about" || u.scheme == "data" || u.scheme == "blob") return false
            openOutside(u)
            return true
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            failed = null
            errorView.visibility = View.GONE
            addressView.text = url
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            progress.visibility = View.INVISIBLE
            val f = failed
            if (f != null) {
                errorText.text = "Nothing could be shown at\n${url ?: startUrl}\n\n$f\n\nIf the program is still starting, " +
                    "wait a moment and try again."
                errorView.visibility = View.VISIBLE
            }
        }

        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
            if (request?.isForMainFrame == true) failed = error?.description?.toString() ?: "The page did not load."
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onReceivedTitle(view: WebView?, title: String?) {
            if (!title.isNullOrBlank() && !title.startsWith("http")) titleView.text = title
        }

        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            progress.progress = newProgress
            progress.visibility = if (newProgress in 0..99) View.VISIBLE else View.INVISIBLE
        }

        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
            val level = when (message.messageLevel()) {
                ConsoleMessage.MessageLevel.ERROR -> "error"
                ConsoleMessage.MessageLevel.WARNING -> "warn"
                ConsoleMessage.MessageLevel.DEBUG -> "debug"
                else -> "log"
            }
            if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR) errors++
            val where = message.sourceId()?.substringAfterLast('/')?.takeIf { it.isNotEmpty() }?.let { "  ($it:${message.lineNumber()})" }.orEmpty()
            consoleLog.addMessage(level, message.message(), where)
            scheduleLog()
            return true
        }
    }

    // ------------------------------------------------------------------ the rest

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            consoleBox.visibility == View.VISIBLE -> showConsole(false)
            ::web.isInitialized && web.canGoBack() -> web.goBack()
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (::web.isInitialized) web.destroy()
        unlist?.invoke()
        server?.close()
        server = null
        super.onDestroy()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_ROOT = "root"
        private const val EXTRA_PATH = "path"
        private const val EXTRA_TITLE = "title"

        /** Opens the address of a program that serves on this phone. */
        fun openUrl(context: Context, url: String) {
            context.startActivity(Intent(context, WebViewActivity::class.java).putExtra(EXTRA_URL, url).putExtra(EXTRA_TITLE, url))
        }

        /** Opens [relative] of the folder [root], served on this phone while the screen is open. */
        fun openSite(context: Context, root: String, relative: String, title: String) {
            context.startActivity(
                Intent(context, WebViewActivity::class.java)
                    .putExtra(EXTRA_ROOT, root)
                    .putExtra(EXTRA_PATH, relative)
                    .putExtra(EXTRA_TITLE, title),
            )
        }
    }
}
