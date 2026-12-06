package com.whatcode.lsp

import android.app.AlertDialog
import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.Spannable
import android.text.SpannableString
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.whatcode.ui.AppTheme

/**
 * A long list a server gave (symbols, references, problems) in a dialog with a filter box, as Go to symbol has: a tap on a
 * line calls [show]'s `onPick` with its place in the list that was given. The first line of a label is its name; the
 * lines after it are shown smaller. A short list has no filter box, as it would only take room from a small screen.
 */
internal object FilterList {

    /** Lists with more lines than this get a filter box. */
    const val FILTER_ABOVE = 7

    fun show(context: Context, title: String, labels: List<String>, onPick: (Int) -> Unit) {
        val palette = AppTheme.palette(context)
        val metrics = context.resources.displayMetrics
        fun dp(v: Int) = (v * metrics.density).toInt()
        var shown: List<Int> = labels.indices.toList()
        var dialog: AlertDialog? = null

        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(i: Int) = labels[shown[i]]
            override fun getItemId(i: Int) = shown[i].toLong()
            override fun getView(i: Int, convert: View?, parent: ViewGroup?): View {
                val row = (convert as? TextView) ?: TextView(context).apply {
                    setTextColor(palette.text)
                    textSize = 15f
                    setPadding(dp(8), dp(10), dp(8), dp(10))
                    maxLines = 4
                    ellipsize = TextUtils.TruncateAt.END
                }
                row.text = styled(labels[shown[i]], palette.muted)
                return row
            }
        }
        val listView = ListView(context).apply {
            this.adapter = adapter
            divider = null
            setOnItemClickListener { _, _, i, _ ->
                val place = shown[i]
                dialog?.dismiss()
                onPick(place)
            }
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), 0)
        }
        if (labels.size > FILTER_ABOVE) {
            val filter = EditText(context).apply {
                hint = "Filter ${labels.size} lines"
                setSingleLine()
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                setTextColor(palette.text)
                setHintTextColor(palette.muted)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(s: Editable?) {
                        shown = ListFilter.filter(labels, s?.toString().orEmpty())
                        adapter.notifyDataSetChanged()
                    }
                })
            }
            box.addView(filter, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        // A phone held upright has room for most of this; held sideways the list gets what is left of the screen.
        val tall = minOf(dp(380), metrics.heightPixels * 55 / 100)
        box.addView(listView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, tall))
        dialog = AppTheme.dialogBuilder(context)
            .setTitle(title)
            .setView(box)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        dialog.show()
        AppTheme.styleDialog(dialog, context)
    }

    /** [label] with every line after the first smaller and in the muted colour. */
    private fun styled(label: String, muted: Int): CharSequence {
        val cut = label.indexOf('\n')
        if (cut < 0) return label
        val out = SpannableString(label)
        out.setSpan(RelativeSizeSpan(0.85f), cut + 1, label.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        out.setSpan(ForegroundColorSpan(muted), cut + 1, label.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        return out
    }
}
