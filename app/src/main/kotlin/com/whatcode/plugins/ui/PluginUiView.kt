package com.whatcode.plugins.ui

import android.content.Context
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Switch
import android.widget.TextView
import com.whatcode.plugins.PluginUi
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.VectorIcon

/**
 * Draws a [UiDocument] with the app's own colours and icons, so a plugin's screen looks like the rest of the app. A
 * plugin names a [Tone], never a colour. What the person types or chooses goes into [values]; [onAction] is told when a
 * button, an item or a field's Done is pressed (the action's name, and the id of the item or null).
 */
class PluginUiView(
    private val context: Context,
    private val palette: AppTheme.Palette,
    private val values: UiValues,
    private val onAction: (action: String, item: String?) -> Unit,
) {
    private val density = context.resources.displayMetrics.density

    private fun dp(v: Int): Int = (v * density).toInt()

    /** The view of [document]. Call [UiValues.show] first, so the fields start with what the person already typed. */
    fun render(document: UiDocument): View = node(document.body, insideRow = false)

    /** Draws [document] into [box] in place of what is there; the field being typed in keeps the keyboard and its cursor. */
    fun renderInto(box: ViewGroup, document: UiDocument) {
        val focused = box.findFocus() as? EditText
        val tag = focused?.tag
        val at = focused?.selectionStart ?: -1
        values.show(document)
        val view = render(document)
        box.removeAllViews()
        box.addView(view)
        if (tag == null) return
        (view.findViewWithTag<View>(tag) as? EditText)?.let {
            it.requestFocus()
            it.setSelection(at.coerceIn(0, it.text.length))
        }
    }

    private fun toneColor(tone: Tone): Int = when (tone) {
        Tone.DEFAULT -> palette.text
        Tone.MUTED -> palette.muted
        Tone.ACCENT -> palette.accent
        Tone.DANGER -> PluginUi.danger(palette)
        Tone.SUCCESS -> if (palette.isLight) 0xFF1B6E34.toInt() else 0xFF8BD79B.toInt()
    }

    private fun node(n: UiNode, insideRow: Boolean): View = when (n) {
        is UiBox -> box(n)
        is UiText -> text(n)
        is UiIcon -> icon(n)
        is UiButton -> button(n)
        is UiInput -> input(n)
        is UiSwitch -> switch(n)
        is UiChoice -> choice(n)
        is UiList -> list(n)
        is UiTree -> tree(n)
        is UiProgress -> progress(n)
        is UiDivider -> View(context).apply {
            setBackgroundColor(palette.outline)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1).coerceAtLeast(1))
        }
        is UiSpacer -> View(context).apply { minimumHeight = dp(n.size); minimumWidth = dp(n.size) }
    }

    private fun box(b: UiBox): View {
        val row = b.kind == UiBox.Kind.ROW
        val layout = LinearLayout(context).apply {
            orientation = if (row) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            if (row) gravity = Gravity.CENTER_VERTICAL
            if (b.kind == UiBox.Kind.CARD) {
                background = AppTheme.card(context, palette, 14f)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
        }
        b.children.forEachIndexed { i, child ->
            val view = node(child, row)
            val params = if (row) {
                // A text in a row takes the room that is left and wraps; the other pieces keep their own size.
                // Fields and bars have no width of their own to keep, so they share what is left too.
                if (child is UiText || child is UiInput || child is UiChoice || child is UiProgress) LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                else LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            } else {
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            if (i > 0) {
                if (row) params.leftMargin = dp(b.gap) else params.topMargin = dp(b.gap)
            }
            layout.addView(view, params)
        }
        return layout
    }

    private fun text(t: UiText): View = TextView(context).apply {
        text = t.text
        setTextColor(if (t.style == TextStyle.CAPTION && t.tone == Tone.DEFAULT) palette.muted else toneColor(t.tone))
        when (t.style) {
            TextStyle.BODY -> textSize = 14f
            TextStyle.TITLE -> { textSize = 20f; typeface = Typeface.DEFAULT_BOLD }
            TextStyle.HEADING -> { textSize = 16f; typeface = Typeface.DEFAULT_BOLD }
            TextStyle.CAPTION -> textSize = 12f
            TextStyle.CODE -> { textSize = 13f; typeface = Typeface.MONOSPACE }
        }
        setTextIsSelectable(t.style == TextStyle.CODE)
    }

    private fun iconOf(name: String): Icon? = Icon.values().firstOrNull { it.name.equals(name, ignoreCase = true) }

    private fun icon(i: UiIcon): View = ImageView(context).apply {
        iconOf(i.icon)?.let { setImageDrawable(VectorIcon(it, dp(22))) }
        scaleType = ImageView.ScaleType.CENTER
        setColorFilter(toneColor(i.tone))
        if (i.label.isNotEmpty()) contentDescription = i.label else importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        minimumWidth = dp(28)
        minimumHeight = dp(28)
    }

    private fun button(b: UiButton): View = Button(context).apply {
        text = b.label
        AppTheme.button(context, this, palette, primary = b.kind == ButtonKind.PRIMARY)
        if (b.kind == ButtonKind.DANGER) setTextColor(PluginUi.danger(palette))
        minHeight = dp(48)
        b.icon?.let { name ->
            iconOf(name)?.let {
                val d = VectorIcon(it, dp(18))
                d.setBounds(0, 0, dp(18), dp(18))
                d.setColorFilter(currentTextColor, PorterDuff.Mode.SRC_IN)
                setCompoundDrawables(d, null, null, null)
                compoundDrawablePadding = dp(8)
            }
        }
        isEnabled = b.enabled
        alpha = if (b.enabled) 1f else 0.5f
        setOnClickListener { onAction(b.action, null) }
    }

    private fun labelled(label: String, field: View): View {
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (label.isNotEmpty()) {
            column.addView(TextView(context).apply {
                text = label
                setTextColor(palette.muted)
                textSize = 12f
                setPadding(0, 0, 0, dp(4))
            })
        }
        column.addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return column
    }

    private fun input(i: UiInput): View {
        val edit = EditText(context).apply {
            tag = "input:${i.id}"
            setText(values[i.id] as? String ?: i.value)
            hint = i.hint
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            textSize = 14f
            background = AppTheme.rounded(context, palette.key, 10f, palette.outline)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            minHeight = dp(48)
            if (i.lines > 1) {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                minLines = i.lines
                maxLines = i.lines
                gravity = Gravity.TOP or Gravity.START
            } else {
                inputType = InputType.TYPE_CLASS_TEXT
                setSingleLine()
                imeOptions = EditorInfo.IME_ACTION_DONE
            }
            contentDescription = i.label.ifEmpty { i.hint }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    values.set(i.id, s?.toString().orEmpty())
                }
            })
            val action = i.action
            if (action != null && i.lines <= 1) {
                setOnEditorActionListener { _, id, event ->
                    if (id == EditorInfo.IME_ACTION_DONE || event?.keyCode == android.view.KeyEvent.KEYCODE_ENTER) {
                        onAction(action, null)
                        true
                    } else false
                }
            }
        }
        return labelled(i.label, edit)
    }

    private fun switch(s: UiSwitch): View = Switch(context).apply {
        text = s.label
        setTextColor(palette.text)
        textSize = 14f
        minHeight = dp(48)
        isChecked = values[s.id] as? Boolean ?: s.value
        thumbTintList = AppTheme.switchTint(palette)
        trackTintList = AppTheme.switchTint(palette)
        setOnCheckedChangeListener { _, on ->
            values.set(s.id, on)
            s.action?.let { onAction(it, null) }
        }
    }

    private fun choice(c: UiChoice): View {
        fun labelOf(value: Any?) = c.options.firstOrNull { it.value == value }?.label ?: c.options.first().label
        val button = Button(context)
        AppTheme.button(context, button, palette)
        button.minHeight = dp(48)
        button.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        button.text = labelOf(values[c.id] ?: c.value)
        val down = VectorIcon(Icon.DOWN, dp(18))
        down.setBounds(0, 0, dp(18), dp(18))
        down.setColorFilter(palette.muted, PorterDuff.Mode.SRC_IN)
        button.setCompoundDrawables(null, null, down, null)
        button.compoundDrawablePadding = dp(8)
        button.contentDescription = "${c.label}: ${button.text}"
        button.setOnClickListener {
            val labels = c.options.map { it.label }.toTypedArray()
            val chosen = c.options.indexOfFirst { it.value == (values[c.id] ?: c.value) }.coerceAtLeast(0)
            val dialog = AppTheme.dialogBuilder(context)
                .setTitle(c.label.ifEmpty { null })
                .setSingleChoiceItems(labels, chosen) { d, which ->
                    values.set(c.id, c.options[which].value)
                    button.text = c.options[which].label
                    d.dismiss()
                    c.action?.let { onAction(it, null) }
                }
                .setNegativeButton("Cancel", null)
                .create()
            dialog.show()
            AppTheme.styleDialog(dialog, context)
        }
        return labelled(c.label, button)
    }

    private fun list(l: UiList): View {
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        for (item in l.items) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setPadding(dp(4), dp(8), dp(4), dp(8))
            }
            item.icon?.let { name ->
                iconOf(name)?.let {
                    row.addView(
                        ImageView(context).apply {
                            setImageDrawable(VectorIcon(it, dp(22)))
                            scaleType = ImageView.ScaleType.CENTER
                            setColorFilter(palette.muted)
                            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        },
                        LinearLayout.LayoutParams(dp(32), dp(32)).apply { rightMargin = dp(8) },
                    )
                }
            }
            val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(TextView(context).apply {
                text = item.title
                setTextColor(palette.text)
                textSize = 15f
            })
            if (item.subtitle.isNotEmpty()) {
                texts.addView(TextView(context).apply {
                    text = item.subtitle
                    setTextColor(palette.muted)
                    textSize = 12f
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                })
            }
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val action = item.action
            if (action != null) {
                row.isClickable = true
                row.isFocusable = true
                row.background = AppTheme.pressable(context, Color.TRANSPARENT, palette.ripple, 8f)
                row.setOnClickListener { onAction(action, item.id) }
            }
            column.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        return column
    }

    /** Which entries of trees the person has opened (true) or closed (false), by id. It outlives a redraw of the same screen. */
    private val treeOpen = HashMap<String, Boolean>()

    private fun tree(t: UiTree): View {
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        fun isOpen(n: UiTreeNode) = treeOpen.getOrPut(n.id) { n.expanded }

        fun draw() {
            column.removeAllViews()
            fun add(n: UiTreeNode, depth: Int) {
                val branch = n.children.isNotEmpty()
                val open = branch && isOpen(n)
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(44)
                    setPadding(dp(4 + 18 * depth), dp(6), dp(4), dp(6))
                }
                // The arrow is the only thing that opens and closes an entry that also has an action of its own.
                val arrow = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    if (branch) {
                        setImageDrawable(VectorIcon(if (open) Icon.DOWN else Icon.NEXT, dp(18)))
                        setColorFilter(palette.muted)
                        contentDescription = (if (open) "Close " else "Open ") + n.title
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            treeOpen[n.id] = !open
                            draw()
                        }
                    } else {
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }
                }
                row.addView(arrow, LinearLayout.LayoutParams(dp(32), dp(32)))
                n.icon?.let { name ->
                    iconOf(name)?.let {
                        row.addView(
                            ImageView(context).apply {
                                setImageDrawable(VectorIcon(it, dp(20)))
                                scaleType = ImageView.ScaleType.CENTER
                                setColorFilter(palette.muted)
                                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                            },
                            LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(6) },
                        )
                    }
                }
                val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                texts.addView(TextView(context).apply {
                    text = n.title
                    setTextColor(palette.text)
                    textSize = 15f
                })
                if (n.subtitle.isNotEmpty()) {
                    texts.addView(TextView(context).apply {
                        text = n.subtitle
                        setTextColor(palette.muted)
                        textSize = 12f
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                    })
                }
                row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                val action = n.action
                if (action != null || branch) {
                    row.isClickable = true
                    row.isFocusable = true
                    row.background = AppTheme.pressable(context, Color.TRANSPARENT, palette.ripple, 8f)
                    row.setOnClickListener {
                        if (action != null) {
                            onAction(action, n.id)
                        } else {
                            treeOpen[n.id] = !open
                            draw()
                        }
                    }
                }
                column.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                if (open) n.children.forEach { add(it, depth + 1) }
            }
            t.nodes.forEach { add(it, 0) }
        }

        draw()
        return column
    }

    private fun progress(p: UiProgress): View {
        val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            val v = p.value
            if (v == null) {
                isIndeterminate = true
            } else {
                isIndeterminate = false
                progress = (v * 1000).toInt()
            }
            progressTintList = android.content.res.ColorStateList.valueOf(palette.accent)
            indeterminateTintList = android.content.res.ColorStateList.valueOf(palette.accent)
            contentDescription = p.label.ifEmpty { "Progress" }
        }
        return labelled(p.label, bar)
    }
}
