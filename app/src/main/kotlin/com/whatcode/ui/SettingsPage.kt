package com.whatcode.ui

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.widget.SeekBar
import android.text.TextWatcher
import android.text.InputFilter
import android.text.Editable
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.whatcode.settings.TweakSettings
import com.whatcode.settings.Tweaks
import com.whatcode.settings.sync.SettingsSync

/**
 * The one frame every settings screen is built on (the Settings hub, Appearance, Typing, Tabs, Autosave, the Key
 * Editor, Update App, Import and export, Syntax colors): the top bar with the back arrow and [title], the edge-to-edge
 * window handling, a scrolling column called [content], and the helpers to fill it. A page only says what is on it,
 * in [render], which is called again whenever the page changes.
 *
 * A page that has to set something up before its first [render] (a controller, a loaded list) does it in [onPrepare].
 */
abstract class SettingsPage(private val title: String) : Activity() {

    private var currentPalette: AppTheme.Palette? = null

    /** The colours of the theme that is showing. [rebuild] reads them again after the theme was changed on this page. */
    protected val palette: AppTheme.Palette
        get() = currentPalette ?: AppTheme.palette(this).also { currentPalette = it }
    protected val colorBg: Int get() = palette.background
    protected val colorBar: Int get() = palette.surface
    protected val colorKey: Int get() = palette.key
    protected val colorKeyHi: Int get() = palette.keyPressed
    protected val colorText: Int get() = palette.text
    protected val colorMuted: Int get() = palette.muted
    protected val colorAccent: Int get() = palette.accent

    protected lateinit var content: LinearLayout

    /** The scrolling frame around [content], for a page that keeps its scroll position when it redraws itself. */
    protected lateinit var scroll: ScrollView
        private set

    /** True once the page has been built, so a callback that arrives early can tell whether it may call [render]. */
    protected val built: Boolean get() = ::content.isInitialized

    /** True while "Return to default" is waiting for its second tap. */
    private var confirmReset = false

    /**
     * When set, every switch, choice and number row added from now on is dimmed, and a tap on it says this. A page sets
     * it for a whole part that another setting turns off, and clears it after that part.
     */
    protected var lockedBecause: String? = null

    /** Why a row is off, or null when it works. */
    private fun offReason(enabled: Boolean, why: String?): String? =
        lockedBecause ?: if (enabled) null else why ?: "Not available with the current settings."

    /** Dims a button row and makes a tap on it say [why] instead of doing what it did. */
    protected fun disableRow(row: Button, why: String) {
        row.alpha = DISABLED_ALPHA
        row.contentDescription = "${row.text}. Unavailable: $why"
        row.setOnClickListener { Toast.makeText(this, why, Toast.LENGTH_SHORT).show() }
    }

    /** A disabled switch ignores taps, so this one answers them with the reason. */
    private class ExplainedSwitch(context: Context, private val why: String?) : Switch(context) {
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (why == null) return super.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP) Toast.makeText(context, why, Toast.LENGTH_SHORT).show()
            return true
        }
    }

    /** Fills [content] from the saved settings. Starts by removing everything that is there. */
    protected abstract fun render()

    /** Called once, after the window is set up and before the page is built. For what [render] needs to find ready. */
    protected open fun onPrepare() {}

    override fun onPause() {
        super.onPause()
        // Settings may have changed on this page: settings sync saves them if it is on.
        SettingsSync.onScreenLeft(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppTheme.applyActivityTheme(this)
        super.onCreate(savedInstanceState)
        AppTheme.applyWindow(this)
        onPrepare()
        buildUi()
        render()
    }

    /**
     * Builds the page again with the colours that are now chosen, for a page where Light / Dark / System, the accent
     * or the dark style can be changed. The scroll position stays where it was.
     */
    protected fun rebuild() {
        val y = scroll.scrollY
        currentPalette = null
        AppTheme.applyWindow(this)
        buildUi()
        render()
        scroll.post { scroll.scrollTo(0, y) }
    }

    protected fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    protected fun button(label: String, onClick: () -> Unit): Button = button(label, false, onClick)

    /** A button that can be the page's main action ([primary] gives it the accent look). */
    protected fun button(label: String, primary: Boolean, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 13f
        setTextColor(colorText)
        AppTheme.button(this@SettingsPage, this, palette, primary)
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(14), 0, dp(14), 0)
        setOnClickListener { onClick() }
    }

    /** A full-width, left-aligned button. */
    protected fun wide(label: String, onClick: () -> Unit): Button = button(label, onClick).apply {
        textSize = 15f
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        setPadding(dp(16), 0, dp(16), 0)
    }

    /** One row of [actionGroup]. A [danger] row removes something, and is drawn in the error colour. */
    protected class ActionRow(val label: String, val danger: Boolean = false, val onClick: () -> Unit)

    /** Adds the actions that belong together as one card, with a thin line between them. Adds nothing for no rows. */
    protected fun actionGroup(rows: List<ActionRow>) {
        if (rows.isEmpty()) return
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val stroke = if (rows.all { it.danger }) palette.error else palette.outline
            background = AppTheme.rounded(this@SettingsPage, palette.surface, 14f, stroke)
            clipToOutline = true
            // Inside the border, so a row's ripple does not paint over it.
            setPadding(1, 1, 1, 1)
        }
        rows.forEachIndexed { i, row ->
            if (i > 0) {
                card.addView(
                    View(this).apply { setBackgroundColor(palette.outline) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { setMargins(dp(16), 0, 0, 0) },
                )
            }
            card.addView(actionRow(row), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        content.addView(
            card,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(4), 0, dp(4)) },
        )
    }

    private fun actionRow(row: ActionRow) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(52)
        setPadding(dp(16), dp(8), dp(12), dp(8))
        background = AppTheme.pressable(this@SettingsPage, Color.TRANSPARENT, palette.ripple, 0f)
        isClickable = true
        isFocusable = true
        setOnClickListener { row.onClick() }
        addView(TextView(this@SettingsPage).apply {
            text = row.label
            textSize = 15f
            setTextColor(if (row.danger) palette.error else colorText)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(TextView(this@SettingsPage).apply {
            text = "›"
            textSize = 22f
            setTextColor(if (row.danger) palette.error else colorMuted)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })
    }

    protected fun sectionTitle(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(colorAccent)
        textSize = 12f
        letterSpacing = 0.1f
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(24), 0, dp(10))
    }

    protected fun muted(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(colorMuted)
        textSize = 13f
        setPadding(0, 0, 0, dp(4))
    }

    /**
     * A switch with its label. [onChange] gets the new state; the choice is not saved by this helper. A switch that
     * is not [enabled] is dimmed, and a tap on it says [why].
     */
    protected fun toggle(
        label: String, on: Boolean, enabled: Boolean = true, why: String? = null, onChange: (Boolean) -> Unit,
    ): Switch = ExplainedSwitch(this, offReason(enabled, why)).apply {
        text = label
        setTextColor(colorText)
        textSize = 15f
        isChecked = on
        thumbTintList = AppTheme.switchTint(palette)
        trackTintList = AppTheme.switchTint(palette)
        background = AppTheme.card(this@SettingsPage, palette, 14f)
        setPadding(dp(16), dp(10), dp(12), dp(10))
        val off = offReason(enabled, why)
        isEnabled = off == null
        alpha = if (off == null) 1f else DISABLED_ALPHA
        if (off != null) contentDescription = "$label. Unavailable: $off"
        setOnCheckedChangeListener { _, checked ->
            confirmReset = false
            onChange(checked)
        }
    }

    /**
     * One choice in a list of choices, of which a tick shows the chosen one. [onPick] saves the choice; the page is
     * drawn again afterwards, so the tick moves. A choice that is not [enabled] is dimmed, and a tap on it says [why].
     */
    protected fun choice(label: String, chosen: Boolean, enabled: Boolean = true, why: String? = null, onPick: () -> Unit): Button =
        wide((if (chosen) "✓  " else "     ") + label) {
            confirmReset = false
            onPick()
            render()
        }.apply {
            if (chosen) setTextColor(colorAccent)
            background = AppTheme.pressable(this@SettingsPage, if (chosen) palette.accentSoft else palette.surface, palette.ripple, 12f, palette.outline)
            offReason(enabled, why)?.let { disableRow(this, it) }
        }

    /**
     * Adds a list of choices, one row per item of [options], with a tick on [chosen]. [onPick] saves the one tapped,
     * and the page is drawn again.
     */
    protected fun <T> choices(
        options: List<T>, chosen: T, label: (T) -> String, enabled: Boolean = true, why: String? = null, onPick: (T) -> Unit,
    ) {
        for (option in options) {
            content.addView(
                choice(label(option), option == chosen, enabled, why) { onPick(option) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { setMargins(0, 0, 0, dp(4)) }
            )
        }
    }

    /** Adds a switch, with [note] under it in small grey text when there is one. */
    protected fun switchRow(
        label: String, on: Boolean, note: String? = null, enabled: Boolean = true, why: String? = null, onChange: (Boolean) -> Unit,
    ) {
        content.addView(
            toggle(label, on, enabled, why, onChange),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, dp(4), 0, dp(4)) }
        )
        if (note != null) content.addView(muted(note))
    }

    /**
     * Adds a row for a whole number: the label and the value ([show] writes it in words), which opens a drop-down of
     * [presets] and "Custom…", where any number from [min] to [max] can be typed. [onPick] saves the choice; the page
     * is drawn again afterwards. [note] goes under the row in small grey text.
     */
    protected fun numberRow(
        label: String, value: Int, presets: List<Int>, min: Int, max: Int,
        show: (Int) -> String = { it.toString() }, note: String? = null, enabled: Boolean = true, why: String? = null, onPick: (Int) -> Unit,
    ) {
        val row = wide("$label   ·   ${show(value)}  ▾") {}
        val off = offReason(enabled, why)
        if (off == null) {
            row.setOnClickListener {
                val popup = ThemedPopup(this, row)
                presets.forEachIndexed { i, v -> popup.menu.add(0, i, i, show(v)).apply { isCheckable = true; isChecked = v == value } }
                popup.menu.add(0, presets.size, presets.size, "Custom…").apply { isCheckable = true; isChecked = value !in presets }
                popup.setOnMenuItemClickListener { item ->
                    confirmReset = false
                    if (item.itemId < presets.size) {
                        onPick(presets[item.itemId])
                        render()
                    } else {
                        askNumber(label, value, min, max) {
                            onPick(it)
                            render()
                        }
                    }
                    true
                }
                popup.show()
            }
        }
        row.background = AppTheme.pressable(this, palette.surface, palette.ripple, 12f, palette.outline)
        if (off != null) disableRow(row, off)
        content.addView(
            row,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)).apply { setMargins(0, dp(4), 0, dp(4)) }
        )
        if (note != null) content.addView(muted(note))
    }

    /** Adds the advanced choices of [group]; see [Tweaks]. */
    protected fun tweakRows(group: Tweaks.Group) {
        val saved = TweakSettings(this)
        for (tweak in Tweaks.of(group)) {
            val value = saved[tweak]
            when {
                tweak.isSwitch -> switchRow(tweak.title, value != 0, note = tweak.about) {
                    saved[tweak] = if (it) 1 else 0
                    render()
                }
                tweak.choices.isNotEmpty() -> {
                    content.addView(muted(tweak.title))
                    choices(tweak.choices.indices.toList(), value, { tweak.choices[it] }) { saved[tweak] = it }
                }
                else -> numberRow(tweak.title, value, tweak.presets, tweak.range.first, tweak.range.last, tweak::show, note = tweak.about) {
                    saved[tweak] = it
                }
            }
        }
    }

    /** Asks for a whole number from [min] to [max] in a dialog; a number outside that is explained and the dialog stays. */
    private fun askNumber(title: String, initial: Int, min: Int, max: Int, onNumber: (Int) -> Unit) {
        val input = EditText(this).apply {
            setText(initial.toString())
            setSingleLine()
            inputType = InputType.TYPE_CLASS_NUMBER
            setSelection(text.length)
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val dialog = AppTheme.dialogBuilder(this)
            .setTitle(title)
            .setMessage("From $min to $max.")
            .setView(box)
            .setPositiveButton("Set", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        AppTheme.styleDialog(dialog, this)
        // The button must not close the dialog when the number is no good, so its click is set after show().
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val n = input.text.toString().trim().toIntOrNull()
            if (n == null || n < min || n > max) {
                input.error = "Type a number from $min to $max."
            } else {
                dialog.dismiss()
                onNumber(n)
            }
        }
        input.requestFocus()
    }

    /** Drops a waiting "Return to default" question, for a page whose other controls make it out of date. */
    protected fun cancelReset() {
        confirmReset = false
    }

    /**
     * The "Defaults" section: a button ([label]) that asks [question] and then calls [reset]. [onAsk] runs when the
     * question is first shown.
     */
    protected fun defaultsSection(
        question: String,
        done: String,
        label: String = "Return to default",
        onAsk: () -> Unit = {},
        reset: () -> Unit,
    ) {
        content.addView(sectionTitle("DEFAULTS"))
        if (!confirmReset) {
            content.addView(
                wide(label) {
                    confirmReset = true
                    onAsk()
                    render()
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48))
            )
            return
        }
        content.addView(muted(question))
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        line.addView(
            wide("Return") {
                reset()
                confirmReset = false
                Toast.makeText(this, done, Toast.LENGTH_SHORT).show()
                render()
            }.apply { setTextColor(colorAccent) },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(0, 0, dp(8), 0) }
        )
        line.addView(
            wide("Cancel") {
                confirmReset = false
                render()
            },
            LinearLayout.LayoutParams(0, dp(48), 1f)
        )
        content.addView(line)
    }

    /**
     * A colour editor: a sample, three sliders, a hex field and the buttons. [judge] gives the colour that would be
     * shown for the one being edited, with a note about it. Nothing is saved until [onUse].
     */
    protected fun colorEditor(
        name: String, initial: Int, sample: String, face: Typeface, back: Int,
        judge: (Int) -> Pair<Int, String>, onUse: (Int) -> Unit, onDefault: () -> Unit, onCancel: () -> Unit,
    ): View {
        var draft = initial or 0xFF000000.toInt()
        val p = palette
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(p.accentSoft)
            setPadding(dp(16), dp(4), dp(16), dp(16))
        }

        val preview = TextView(this).apply {
            textSize = 15f
            typeface = face
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        val hexField = EditText(this).apply {
            setText(Hex.format(draft))
            setTextColor(p.text)
            setHintTextColor(p.muted)
            hint = "#RRGGBB"
            textSize = 16f
            typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            filters = arrayOf(InputFilter.LengthFilter(7))
            isSingleLine = true
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = AppTheme.rounded(this@SettingsPage, p.surface, 12f, p.outline)
            contentDescription = "Hex color for $name"
        }
        val note = TextView(this).apply {
            textSize = 13f
            setTextColor(p.muted)
            setPadding(0, dp(8), 0, 0)
        }

        val sliders = ArrayList<SeekBar>()
        var updating = false

        fun show() {
            val (shown, words) = judge(draft)
            preview.text = "$sample   Aa"
            preview.setTextColor(shown)
            preview.background = AppTheme.rounded(this, back, 12f, p.outline)
            note.text = words
        }

        fun setDraft(color: Int, fromHex: Boolean) {
            draft = color or 0xFF000000.toInt()
            updating = true
            sliders[0].progress = (draft shr 16) and 0xFF
            sliders[1].progress = (draft shr 8) and 0xFF
            sliders[2].progress = draft and 0xFF
            if (!fromHex) hexField.setText(Hex.format(draft))
            updating = false
            show()
        }

        val names = listOf("Red", "Green", "Blue")
        for (i in 0 until 3) {
            val bar = SeekBar(this).apply {
                max = 255
                progressTintList = ColorStateList.valueOf(p.accent)
                thumbTintList = ColorStateList.valueOf(p.accent)
                progressBackgroundTintList = ColorStateList.valueOf(p.outline)
                contentDescription = "${names[i]} amount for $name"
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                        if (updating || !fromUser) return
                        val shift = 16 - 8 * i
                        setDraft((draft and (0xFF shl shift).inv()) or (value shl shift), false)
                    }
                    override fun onStartTrackingTouch(bar: SeekBar) {}
                    override fun onStopTrackingTouch(bar: SeekBar) {}
                })
            }
            sliders.add(bar)
        }

        box.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(0, dp(8), 0, dp(8))
        })
        for (i in 0 until 3) {
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            line.addView(TextView(this).apply {
                text = names[i]
                textSize = 13f
                setTextColor(p.muted)
            }, LinearLayout.LayoutParams(dp(52), ViewGroup.LayoutParams.WRAP_CONTENT))
            line.addView(sliders[i], LinearLayout.LayoutParams(0, dp(40), 1f))
            box.addView(line)
        }
        box.addView(hexField, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(0, dp(8), 0, 0)
        })
        box.addView(note)

        hexField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (updating) return
                Hex.parse(s?.toString().orEmpty())?.let { setDraft(it, true) }
            }
        })

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, 0)
        }
        buttons.addView(button("Use this color") {
            // A hex code that is half typed is not saved; the last good colour is.
            onUse(draft)
        }.apply {
            AppTheme.button(this@SettingsPage, this, p, primary = true)
        }, LinearLayout.LayoutParams(0, dp(46), 1.4f).apply { setMargins(0, 0, dp(8), 0) })
        buttons.addView(button("Default") { onDefault() }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { setMargins(0, 0, dp(8), 0) })
        buttons.addView(button("Cancel") { onCancel() }, LinearLayout.LayoutParams(0, dp(46), 1f))
        box.addView(buttons)

        setDraft(draft, false)
        return box
    }

    protected companion object {
        const val DISABLED_ALPHA = 0.4f
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colorBg)
        }

        // Edge-to-edge: keep the page clear of the system bars and the keyboard.
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(i.left, i.top, i.right, i.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(
                    insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom
                )
            }
            insets
        }

        // Top bar: back arrow and the page title.
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(colorBar)
            setPadding(dp(8), dp(6), dp(16), dp(6))
        }
        val back = Icons.button(this, Icon.BACK, "Back", colorText) { finish() }
        bar.addView(back, LinearLayout.LayoutParams(dp(48), dp(44)))
        bar.addView(TextView(this).apply {
            text = title
            setTextColor(colorText)
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
        })
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(32))
        }
        scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(content, AppTheme.scrollContentParams(this))
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
    }
}
