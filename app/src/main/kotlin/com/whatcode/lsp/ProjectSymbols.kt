package com.whatcode.lsp

import android.app.AlertDialog
import android.content.Context
import android.os.Handler
import android.text.Editable
import android.text.InputType
import android.text.Spannable
import android.text.SpannableString
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.whatcode.ui.AppTheme
import java.util.concurrent.Executors

/**
 * The search for a symbol in the whole project, in a dialog with a box to type in: what is typed is sent to the language
 * servers a moment after the typing stops ([WorkspaceSymbols.DEBOUNCE_MS]), as a server filters the project itself and
 * the phone never holds the whole list. The answers of all servers come back put in order by [WorkspaceSymbols.rank]. The
 * list that is showing stays until the next answer comes, so it does not blink while a word is typed. An answer to
 * words that are no longer in the box is thrown away, and an error, a timeout or a server with nothing to say is
 * written in one line under the box, never as a failure.
 *
 * A tap on a symbol closes the dialog and calls [onPick] with it. A symbol whose server sent only its file is first asked
 * where it is (on a thread of its own), and is opened at the top of its file when the server cannot say.
 *
 * Every row is at least 44dp high, and the list is not taller than the screen has room for beside the keyboard.
 */
internal class ProjectSymbols(
    private val context: Context,
    private val handler: Handler,
    private val ui: LspUiSettings,
    /** Asks the servers for the symbols that fit the words; [done] is called on the main thread with the answer, or with the reason there is none. */
    private val search: (query: String, done: (List<WorkspaceSymbol>?, String?) -> Unit) -> Unit,
    /** The folder open in the editor, to write the paths of the files from. */
    private val workspace: () -> String?,
    /** The file being edited, whose symbols are listed first among equals. */
    private val here: () -> String?,
    private val onPick: (WorkspaceSymbol) -> Unit,
) {
    private var dialog: AlertDialog? = null

    /** Changes with every request, so that the answer to words that were since changed is told from the one that is wanted. */
    private var token = 0
    private var pending: Runnable? = null
    private var shown: List<WorkspaceSymbol> = emptyList()

    fun show() {
        val palette = AppTheme.palette(context)
        val metrics = context.resources.displayMetrics
        fun dp(v: Int) = (v * metrics.density).toInt()
        val status = TextView(context).apply {
            setTextColor(palette.muted)
            textSize = 13f
            setPadding(dp(4), dp(6), dp(4), dp(6))
            text = START_HINT
        }
        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(i: Int) = shown[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, convert: View?, parent: ViewGroup?): View {
                val row = (convert as? TextView) ?: TextView(context).apply {
                    setTextColor(palette.text)
                    textSize = 15f
                    minHeight = dp(MIN_ROW_DP)
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    maxLines = 3
                    ellipsize = TextUtils.TruncateAt.END
                }
                row.text = styled(shown[i], palette.muted)
                return row
            }
        }
        val list = ListView(context).apply {
            this.adapter = adapter
            divider = null
            setOnItemClickListener { _, _, i, _ -> shown.getOrNull(i)?.let { choose(it) } }
        }
        fun ask(query: String) {
            val mine = ++token
            if (query.isBlank()) {
                shown = emptyList()
                adapter.notifyDataSetChanged()
                status.text = START_HINT
                return
            }
            status.text = "Searching\u2026"
            search(query) answer@{ symbols, why ->
                if (mine != token || dialog?.isShowing != true) return@answer
                if (symbols == null) {
                    // The list that was showing is kept: it is of the words typed a moment ago, which are mostly the same.
                    status.text = WorkspaceSymbols.explain(why)
                    return@answer
                }
                shown = WorkspaceSymbols.rank(symbols, query, here(), ui.symbolMax) { ui.symbolKinds.allows(it) }
                adapter.notifyDataSetChanged()
                list.setSelection(0)
                status.text = when {
                    shown.isEmpty() -> "Nothing found for \u201C${query.trim()}\u201D."
                    shown.size < symbols.size -> "${shown.size} of ${symbols.size} found"
                    else -> "${shown.size} found"
                }
            }
        }
        val box = EditText(context).apply {
            hint = "Name of a class, function or constant"
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    pending?.let { handler.removeCallbacks(it) }
                    val query = s?.toString().orEmpty()
                    val t = Runnable { ask(query) }
                    pending = t
                    // An emptied box is answered at once: there is nothing to wait for.
                    handler.postDelayed(t, if (query.isBlank()) 0L else WorkspaceSymbols.DEBOUNCE_MS)
                }
            })
            // The search key on the keyboard asks without waiting.
            setOnEditorActionListener { v, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEARCH) {
                    pending?.let { handler.removeCallbacks(it) }
                    ask(v.text.toString())
                    true
                } else {
                    false
                }
            }
        }
        val frame = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), 0)
        }
        frame.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        frame.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // The keyboard is up while words are typed, so the list is shorter than that of FilterList.
        val tall = minOf(dp(320), metrics.heightPixels * 38 / 100)
        frame.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, tall))
        val d = AppTheme.dialogBuilder(context)
            .setTitle("Symbols in the project")
            .setView(frame)
            .setNegativeButton("Cancel", null)
            .create()
        d.setOnDismissListener {
            token++
            pending?.let { handler.removeCallbacks(it) }
            dialog = null
        }
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog = d
        d.show()
        AppTheme.styleDialog(d, context)
        box.requestFocus()
    }

    /** Closes the dialog, if it is showing (the screen is being left). */
    fun dismiss() {
        dialog?.dismiss()
    }

    private fun choose(symbol: WorkspaceSymbol) {
        dialog?.dismiss()
        if (symbol.placed) {
            onPick(symbol)
            return
        }
        // The server sent only the file: it is asked where the symbol is, away from the main thread.
        val client = symbol.owner
        RESOLVER.execute {
            val resolved = try {
                client?.resolveWorkspaceSymbol(symbol) ?: symbol
            } catch (_: Exception) {
                symbol
            }
            handler.post { onPick(resolved) }
        }
    }

    /** The two lines of a symbol: its name and kind, then where it is, smaller and muted; a deprecated one has its name struck through. */
    private fun styled(s: WorkspaceSymbol, muted: Int): CharSequence {
        val title = WorkspaceSymbols.title(s)
        val text = title + "\n" + WorkspaceSymbols.where(s, workspace())
        val out = SpannableString(text)
        out.setSpan(RelativeSizeSpan(0.85f), title.length + 1, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        out.setSpan(ForegroundColorSpan(muted), title.length + 1, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (s.deprecated) out.setSpan(StrikethroughSpan(), 0, s.name.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        return out
    }

    private companion object {
        const val MIN_ROW_DP = 48
        const val START_HINT = "Type part of a name. Servers that have read the project find it in any file."

        /** Fills in where a symbol is; one thread is enough, as a person chooses one symbol at a time. */
        val RESOLVER = Executors.newSingleThreadExecutor { r -> Thread(r, "lsp-symbol").apply { isDaemon = true } }
    }
}
