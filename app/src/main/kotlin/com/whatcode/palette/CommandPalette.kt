package com.whatcode.palette

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.whatcode.ErrorLog
import com.whatcode.settings.ValueStore
import com.whatcode.ui.AppTheme

/** The command palette: a box to type in and the commands that fit, over the screen it was opened from. */
class CommandPalette(
    private val activity: Activity,
    private val registry: CommandRegistry,
    private val showEditor: () -> Unit,
) {
    private var dialog: AlertDialog? = null

    private val recent by lazy {
        val prefs = activity.getSharedPreferences("command_palette", Context.MODE_PRIVATE)
        RecentCommands(object : ValueStore {
            override fun get(key: String): Any? = prefs.all[key]
            override fun put(key: String, value: Any?) {
                prefs.edit().putString(key, value?.toString()).apply()
            }
        })
    }

    fun open() {
        if (dialog?.isShowing == true || activity.isFinishing) return
        val all = registry.commands { owner, e -> ErrorLog.log(activity, "Listing the $owner commands", e) }
        val shown = ArrayList<Command>()
        var selected = 0
        val palette = AppTheme.palette(activity)
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        fun text(size: Float, color: Int) = TextView(activity).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            setTextColor(color)
        }

        class Row(val title: TextView, val category: TextView, val shortcut: TextView) {
            var highlighted = false
        }

        fun newRow(): View {
            val title = text(16f, palette.text)
            val category = text(11f, palette.muted)
            val shortcut = text(12f, palette.muted)
            return LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setPadding(dp(20), dp(6), dp(20), dp(6))
                addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                for (end in listOf(category, shortcut)) {
                    addView(
                        end,
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                            .apply { marginStart = dp(12) },
                    )
                }
                tag = Row(title, category, shortcut)
            }
        }

        fun TextView.showIfAny(value: String?) {
            text = value
            visibility = if (value == null) View.GONE else View.VISIBLE
        }

        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(position: Int) = shown[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val command = shown[position]
                val view = convertView ?: newRow()
                val row = view.tag as Row
                row.title.text = command.title
                row.category.showIfAny(command.category)
                row.shortcut.showIfAny(command.shortcut)
                val highlighted = position == selected
                if (row.highlighted != highlighted) {
                    row.highlighted = highlighted
                    view.setBackgroundColor(if (highlighted) palette.keyPressed else Color.TRANSPARENT)
                }
                return view
            }
        }

        val input = EditText(activity).apply {
            hint = "Type a command"
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            background = AppTheme.rounded(activity, palette.code, 12f, palette.outline)
            minHeight = dp(48)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        val none = text(14f, palette.muted).apply {
            this.text = "No command fits"
            setPadding(dp(20), dp(14), dp(20), dp(14))
        }
        val list = CappedListView(activity, dp(LIST_MAX_DP)).apply {
            this.adapter = adapter
            divider = null
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                input,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { setMargins(dp(16), dp(8), dp(16), dp(4)) },
            )
            addView(none)
            addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        fun refresh() {
            shown.clear()
            shown.addAll(CommandSearch.find(all, input.text.toString(), recent.ids()))
            selected = 0
            none.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
            adapter.notifyDataSetChanged()
            list.setSelection(0)
        }

        fun run(position: Int) {
            val command = shown.getOrNull(position) ?: return
            dialog?.dismiss()
            // After the dialog has gone, so that what the command opens gets the focus.
            activity.window.decorView.post {
                try {
                    recent.record(command.id)
                    if (command.needsEditor) showEditor()
                    command.run()
                } catch (e: Exception) {
                    ErrorLog.log(activity, "Running the command ${command.id}", e)
                    android.widget.Toast.makeText(activity, "That did not work", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }

        fun move(step: Int) {
            if (shown.isEmpty()) return
            selected = (selected + step + shown.size) % shown.size
            adapter.notifyDataSetChanged()
            if (selected < list.firstVisiblePosition || selected >= list.lastVisiblePosition) {
                list.setSelection(maxOf(selected - 2, 0))
            }
        }

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = refresh()
        })
        input.setOnKeyListener { _, code, event ->
            val down = event.action == KeyEvent.ACTION_DOWN
            when (code) {
                KeyEvent.KEYCODE_DPAD_DOWN -> { if (down) move(1); true }
                KeyEvent.KEYCODE_DPAD_UP -> { if (down) move(-1); true }
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { if (down) run(selected); true }
                else -> false
            }
        }
        input.setOnEditorActionListener { _, _, event ->
            if (event == null) run(selected)
            true
        }
        list.setOnItemClickListener { _, _, position, _ -> run(position) }

        val made = AppTheme.dialogBuilder(activity).setView(box).create()
        dialog = made
        refresh()
        made.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
        )
        made.window?.setGravity(Gravity.TOP)
        made.show()
        AppTheme.styleDialog(made, activity)
        input.requestFocus()
    }

    /** A list no taller than [maxHeight], and shorter still where the keyboard leaves less room. */
    private class CappedListView(context: Context, private val maxHeight: Int) : ListView(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val room = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) maxHeight
            else minOf(MeasureSpec.getSize(heightMeasureSpec), maxHeight)
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST))
        }
    }

    companion object {
        private const val LIST_MAX_DP = 420

        /** Ctrl+Shift+P on a hardware keyboard. */
        fun isShortcut(event: KeyEvent): Boolean =
            event.keyCode == KeyEvent.KEYCODE_P && event.isCtrlPressed && event.isShiftPressed &&
                !event.isAltPressed && !event.isMetaPressed
    }
}
