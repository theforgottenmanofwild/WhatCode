package com.whatcode.apk

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.method.HideReturnsTransformationMethod
import android.text.method.PasswordTransformationMethod
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.files.FileNames
import com.whatcode.files.FileOps
import com.whatcode.files.JobProgress
import com.whatcode.files.JobSpeed
import com.whatcode.ui.AppTheme
import com.whatcode.ui.BusyDialog
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The boxes for making archives and for the password of a locked one: the Create archive box (name, format, level,
 * encryption, password, pieces, delete the sources, one archive for each) and the job it starts, and the password box
 * asked for when browsing, opening or extracting.
 */
object ArchiveDialogs {

    private val ui = Handler(Looper.getMainLooper())

    private const val PREFS = "archive_create"

    private fun alive(activity: Activity): Boolean = !activity.isFinishing && !activity.isDestroyed

    private fun dp(context: Context, v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    private fun toast(activity: Activity, msg: String) =
        Toast.makeText(activity.applicationContext, msg, Toast.LENGTH_LONG).show()

    private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: fallback

    /** A field that shows its value with a small arrow and opens a list of the choices when tapped. */
    private class Dropdown<T>(
        private val activity: Activity,
        private val palette: AppTheme.Palette,
        private val options: List<T>,
        private val label: (T) -> String,
        var value: T,
        private val onPick: (T) -> Unit,
    ) {
        private val text = TextView(activity).apply {
            textSize = 15f
            setTextColor(palette.text)
            maxLines = 1
        }
        val view = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(activity, 44)
            setPadding(dp(activity, 12), 0, dp(activity, 12), 0)
            background = AppTheme.rounded(activity, palette.key, 8f, palette.outline)
        }

        init {
            view.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            view.addView(
                TextView(activity).apply {
                    this.text = "\u25BE"
                    textSize = 16f
                    setTextColor(palette.muted)
                },
            )
            view.setOnClickListener { if (view.isEnabled) show() }
            refresh()
        }

        fun refresh() {
            text.text = label(value)
        }

        fun set(newValue: T) {
            value = newValue
            refresh()
        }

        fun setUsable(usable: Boolean) {
            view.isEnabled = usable
            view.alpha = if (usable) 1f else 0.4f
        }

        private fun show() {
            val popup = AppTheme.popup(activity, view)
            options.forEachIndexed { i, option ->
                val item = popup.menu.add(0, i, i, label(option))
                item.isCheckable = true
                item.isChecked = option == value
            }
            popup.setOnMenuItemClickListener { item ->
                value = options[item.itemId]
                refresh()
                onPick(value)
                true
            }
            popup.show()
        }
    }

    // ------------------------------------------------------------------ Create archive

    /**
     * The Create archive box for [sources], which are in [folder]. [preset] is the format to start with (the "Compress to
     * *.zip" and "Compress to *.7z" entries), or null for the one used last. OK makes the archive off the main thread
     * with progress and Cancel. [onSourceDeleted] is told about each source that "Delete source files after compression"
     * removed, and [onDone] when the job has ended, however it ended.
     */
    fun create(
        activity: Activity,
        sources: List<File>,
        folder: File,
        preset: ArchiveFormat?,
        font: Typeface,
        onSourceDeleted: (File) -> Unit,
        onDone: () -> Unit,
    ) {
        if (sources.isEmpty()) return
        val palette = AppTheme.palette(activity)
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val format0 = preset ?: enumOr(prefs.getString("format", null), ArchiveFormat.ZIP)
        var destination = folder

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 4), dp(activity, 20), dp(activity, 4))
        }
        fun wide(topDp: Int = 0) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(activity, topDp) }

        fun caption(text: String) = TextView(activity).apply {
            this.text = text
            textSize = 12f
            setTextColor(palette.muted)
            setPadding(dp(activity, 2), 0, 0, dp(activity, 4))
        }

        // The name, and where the archive goes.
        root.addView(caption("Archive:"), wide())
        val nameRow = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        val nameInput = EditText(activity).apply {
            setText(
                ArchiveNames.suggest(
                    sources.map { it.name to it.isDirectory },
                    folder.name,
                    format0,
                ),
            )
            typeface = font
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSelection(0, text.length - format0.extension.length - 1)
        }
        nameRow.addView(nameInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val where = TextView(activity).apply {
            textSize = 12f
            setTextColor(palette.muted)
            setPadding(dp(activity, 2), dp(activity, 2), 0, 0)
        }
        fun showWhere() {
            where.text = "In ${destination.absolutePath}"
        }
        showWhere()
        val browse = TextView(activity).apply {
            text = "\u2026"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(palette.text)
            background = AppTheme.rounded(activity, palette.key, 8f, palette.outline)
            setOnClickListener {
                askFolder(activity, destination, font) {
                    destination = it
                    showWhere()
                }
            }
        }
        nameRow.addView(
            browse,
            LinearLayout.LayoutParams(dp(activity, 48), dp(activity, 40)).apply { marginStart = dp(activity, 8) },
        )
        root.addView(nameRow, wide())
        root.addView(where, wide())

        // Format and level, side by side.
        var format = format0
        var level = enumOr(prefs.getString("level", null), ArchiveLevel.NORMAL)
        var encryption = enumOr(prefs.getString("encryption", null), ZipEncryption.AES_256)
        var volume = enumOr(prefs.getString("volume", null), ArchiveVolume.NONE)

        val encryptionBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val passwordBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val separate = CheckBox(activity)
        lateinit var levelField: Dropdown<ArchiveLevel>

        fun refreshRows() {
            levelField.setUsable(format.hasLevels)
            encryptionBox.visibility = if (format.choosesEncryption) View.VISIBLE else View.GONE
            passwordBox.visibility = if (format.canEncrypt) View.VISIBLE else View.GONE
        }

        val formatField = Dropdown(activity, palette, ArchiveFormat.values().toList(), { it.label }, format) { picked ->
            format = picked
            val typed = nameInput.text.toString()
            if (typed.isNotBlank()) nameInput.setText(ArchiveNames.retarget(typed, picked))
            refreshRows()
        }
        levelField = Dropdown(activity, palette, ArchiveLevel.values().toList(), { it.label }, level) { level = it }

        val pair = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val left = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        left.addView(caption("Archive format:"))
        left.addView(formatField.view, wide())
        val right = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        right.addView(caption("Compression level:"))
        right.addView(levelField.view, wide())
        pair.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(activity, 6) })
        pair.addView(right, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(activity, 6) })
        root.addView(pair, wide(14))

        // Encryption (zip only) and the password (zip and 7z).
        val encryptionField = Dropdown(activity, palette, ZipEncryption.values().toList(), { it.label }, encryption) { encryption = it }
        encryptionBox.addView(caption("Encryption:"))
        encryptionBox.addView(encryptionField.view, wide())
        root.addView(encryptionBox, wide(14))

        val passwordInput = EditText(activity).apply {
            hint = "Enter password"
            typeface = Typeface.MONOSPACE
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            transformationMethod = PasswordTransformationMethod.getInstance()
        }
        val show = TextView(activity).apply {
            text = "Show"
            textSize = 13f
            setTextColor(palette.accent)
            setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 4), dp(activity, 10))
            setOnClickListener {
                val hidden = passwordInput.transformationMethod is PasswordTransformationMethod
                passwordInput.transformationMethod = if (hidden) HideReturnsTransformationMethod.getInstance() else PasswordTransformationMethod.getInstance()
                passwordInput.setSelection(passwordInput.text.length)
                text = if (hidden) "Hide" else "Show"
            }
        }
        val passwordRow = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        passwordRow.addView(passwordInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        passwordRow.addView(show)
        passwordBox.addView(caption("Password:"))
        passwordBox.addView(passwordRow, wide())
        root.addView(passwordBox, wide(14))

        // Pieces.
        val volumeField = Dropdown(activity, palette, ArchiveVolume.values().toList(), { it.label }, volume) { volume = it }
        root.addView(caption("Split into volumes:"), wide(14))
        root.addView(volumeField.view, wide())

        // Delete the sources, and one archive for each.
        fun check(box: CheckBox, text: String) = box.apply {
            this.text = text
            setTextColor(palette.text)
            buttonTintList = android.content.res.ColorStateList.valueOf(palette.accent)
            textSize = 15f
        }
        val deleteSources = check(CheckBox(activity), "Delete source files after compression")
        root.addView(deleteSources, wide(10))
        check(separate, "Create separate archive")
        separate.isEnabled = sources.size > 1
        separate.alpha = if (separate.isEnabled) 1f else 0.4f
        root.addView(separate, wide(0))

        refreshRows()

        val dialog = AppTheme.dialogBuilder(activity)
            .setTitle("Create archive")
            .setView(ScrollView(activity).apply { addView(root) })
            .setPositiveButton("OK", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.show()
        AppTheme.styleDialog(dialog, activity)
        // OK must not close the box when the name is no good, so its click is set after show().
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val typed = nameInput.text.toString().trim()
            val problem = FileNames.problem(typed)
            if (problem != null) {
                nameInput.error = problem
                return@setOnClickListener
            }
            val name = ArchiveNames.retarget(typed, format)
            val options = ArchiveOptions(
                format = format,
                level = level,
                encryption = encryption,
                password = if (format.canEncrypt) passwordInput.text.toString() else "",
                volume = volume,
                deleteSources = deleteSources.isChecked,
                separate = separate.isEnabled && separate.isChecked,
            )
            prefs.edit()
                .putString("format", format.name)
                .putString("level", level.name)
                .putString("encryption", encryption.name)
                .putString("volume", volume.name)
                .apply()
            dialog.dismiss()
            run(activity, sources, destination, name, options, onSourceDeleted, onDone)
        }
        nameInput.requestFocus()
    }

    /** Asks for the folder the archive goes in, as a path. A folder that is not there yet is made. */
    private fun askFolder(activity: Activity, initial: File, font: Typeface, onFolder: (File) -> Unit) {
        val input = EditText(activity).apply {
            setText(initial.absolutePath)
            typeface = font
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSelection(text.length)
        }
        val box = LinearLayout(activity).apply {
            setPadding(dp(activity, 20), dp(activity, 8), dp(activity, 20), 0)
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val dialog = AppTheme.dialogBuilder(activity)
            .setTitle("Save the archive in")
            .setView(box)
            .setPositiveButton("OK", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        AppTheme.styleDialog(dialog, activity)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val typed = input.text.toString().trim()
            when {
                !typed.startsWith("/") -> input.error = "Type the full path of a folder, starting with /."
                File(typed).exists() && !File(typed).isDirectory -> input.error = "That is a file, not a folder."
                else -> {
                    dialog.dismiss()
                    onFolder(File(typed))
                }
            }
        }
        input.requestFocus()
    }

    /** Makes the archive or archives off the main thread, with a progress box, and says how it went. */
    private fun run(
        activity: Activity,
        sources: List<File>,
        folder: File,
        name: String,
        options: ArchiveOptions,
        onSourceDeleted: (File) -> Unit,
        onDone: () -> Unit,
    ) {
        val stop = AtomicBoolean(false)
        val progress = JobProgress()
        val release = com.whatcode.processes.AppProcesses.task("Compressing $name", folder.path) { stop.set(true) }
        val busy = BusyDialog(activity, ui, "Compressing $name\u2026") { stop.set(true) }.withHide()
        busy.watch(progress)
        busy.start()
        Thread {
            var summary: ArchiveWriter.Summary? = null
            var error: String? = null
            try {
                progress.current = "Preparing\u2026"
                var total = 0L
                for (f in sources) total += FileOps.measure(f, cancelled = { stop.get() })?.bytes ?: 0L
                progress.setTotal(total)
                summary = ArchiveWriter.createInFolder(sources, folder, name, options, { stop.get() }, progress)
            } catch (e: Exception) {
                error = e.message ?: "Compression failed."
            } finally {
                release()
            }
            ui.post {
                busy.end()
                if (!alive(activity)) return@post
                val done = summary
                when {
                    error != null -> toast(activity, error!!)
                    stop.get() -> toast(activity, "Compression cancelled")
                    done == null || done.archives.isEmpty() -> toast(activity, "Nothing was archived.")
                    else -> {
                        val split = if (options.volume.bytes > 0) ", split into volumes" else ""
                        val what = if (done.archives.size == 1) "Created ${done.archives[0].name}" else "Created ${done.archives.size} archives"
                        val speed = JobSpeed.suffix(done.files, done.elapsedMs)
                        val gone = if (done.sourcesDeleted) ". The source files were deleted" else ""
                        toast(activity, "$what (${done.files} files$split)$speed$gone")
                        if (done.sourcesDeleted) sources.filter { !it.exists() }.forEach(onSourceDeleted)
                    }
                }
                onDone()
            }
        }.start()
    }

    // ------------------------------------------------------------------ the password box

    /**
     * Asks for the password of [name] on the main thread. [wrong] says that the last one did not open it. [onPassword]
     * gets what was typed; [onCancel] is called when the box is cancelled instead.
     */
    fun askPassword(activity: Activity, name: String, wrong: Boolean, onCancel: () -> Unit = {}, onPassword: (String) -> Unit) {
        if (!alive(activity)) {
            onCancel()
            return
        }
        passwordDialog(activity, name, wrong, onPassword, onCancel)
    }

    /**
     * Asks for the password from a job's own thread, which waits here for the answer: the typed password, or null when
     * the box is cancelled, or when the screen goes away or the job is stopped while it waits.
     */
    fun askPasswordBlocking(activity: Activity, name: String, wrong: Boolean, stop: AtomicBoolean): String? {
        val latch = CountDownLatch(1)
        var answer: String? = null
        var shown: AlertDialog? = null
        ui.post {
            if (!alive(activity)) {
                latch.countDown()
                return@post
            }
            shown = passwordDialog(activity, name, wrong, { typed ->
                answer = typed
                latch.countDown()
            }, { latch.countDown() })
        }
        while (!latch.await(300, TimeUnit.MILLISECONDS)) {
            if (!alive(activity) || stop.get()) {
                ui.post { runCatching { shown?.dismiss() } }
                return null
            }
        }
        return answer
    }

    private fun passwordDialog(
        activity: Activity,
        name: String,
        wrong: Boolean,
        onPassword: (String) -> Unit,
        onCancel: () -> Unit,
    ): AlertDialog {
        val palette = AppTheme.palette(activity)
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 8), dp(activity, 20), 0)
        }
        box.addView(
            TextView(activity).apply {
                text = if (wrong) "That password did not open $name. Try again." else "$name is locked with a password."
                textSize = 14f
                setTextColor(if (wrong) palette.accent else palette.text)
                setPadding(0, 0, 0, dp(activity, 8))
            },
        )
        val input = EditText(activity).apply {
            hint = "Password"
            typeface = Typeface.MONOSPACE
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            transformationMethod = PasswordTransformationMethod.getInstance()
        }
        val show = TextView(activity).apply {
            text = "Show"
            textSize = 13f
            setTextColor(palette.accent)
            setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 4), dp(activity, 10))
            setOnClickListener {
                val hidden = input.transformationMethod is PasswordTransformationMethod
                input.transformationMethod = if (hidden) HideReturnsTransformationMethod.getInstance() else PasswordTransformationMethod.getInstance()
                input.setSelection(input.text.length)
                text = if (hidden) "Hide" else "Show"
            }
        }
        val row = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(show)
        box.addView(row)

        var finished = false
        val dialog = AppTheme.dialogBuilder(activity)
            .setTitle("Password")
            .setView(box)
            .setPositiveButton("OK", null)
            .setNegativeButton("Cancel", null)
            .setCancelable(true)
            .create()
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnCancelListener {
            if (!finished) {
                finished = true
                onCancel()
            }
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        AppTheme.styleDialog(dialog, activity)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val typed = input.text.toString()
            if (typed.isEmpty()) {
                input.error = "Type the password."
                return@setOnClickListener
            }
            if (!finished) {
                finished = true
                dialog.dismiss()
                onPassword(typed)
            }
        }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            if (!finished) {
                finished = true
                dialog.dismiss()
                onCancel()
            }
        }
        input.requestFocus()
        return dialog
    }
}
