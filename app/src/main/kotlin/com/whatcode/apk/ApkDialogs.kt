package com.whatcode.apk

import com.whatcode.ui.ui
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.CheckBox
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.explorer.logic.ExplorerSort
import com.whatcode.files.JobProgress
import com.whatcode.files.JobSpeed
import com.whatcode.settings.ApkSettings
import com.whatcode.ui.AppTheme
import com.whatcode.ui.BusyDialog
import com.whatcode.update.ApkInstallBus
import com.whatcode.update.InstallResultReceiver
import com.whatcode.update.UpdateController
import com.whatcode.update.Updater
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Dialogs and actions for `.apk` files in the file explorer: tap sheet (C1), detailed info and comparison (C2, C3),
 * and install flow through [Updater] / [InstallResultReceiver] (C4).
 */
object ApkDialogs {

    private val ui = Handler(Looper.getMainLooper())

    private fun alive(activity: Activity): Boolean = !activity.isFinishing && !activity.isDestroyed

    private fun dp(activity: Activity, v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    private fun toast(activity: Activity, msg: String) =
        Toast.makeText(activity.applicationContext, activity.applicationContext.ui(msg), Toast.LENGTH_LONG).show()

    /** Handles a tap on [file] according to [ApkSettings.tapAction]. */
    fun onTap(
        activity: Activity,
        file: File,
        settings: ApkSettings,
        palette: AppTheme.Palette,
        font: Typeface,
        onShare: (File) -> Unit,
        onBrowse: (File) -> Unit,
        onExtract: (File) -> Unit,
        onRefresh: () -> Unit,
    ) {
        when (settings.tapAction) {
            ApkSettings.TapAction.ASK -> showTapSheet(activity, file, settings, palette, font, onShare, onBrowse, onExtract, onRefresh)
            ApkSettings.TapAction.INFO -> showInfo(activity, file, settings, palette, font, onShare, onRefresh)
            ApkSettings.TapAction.INSTALL -> startInstall(activity, file, settings, palette, font, onShare, onRefresh)
            ApkSettings.TapAction.BROWSE -> onBrowse(file)
        }
    }

    /** C1 + C5: Sheet offering Info, Install, Browse contents, Extract and Share for a tapped `.apk` file. */
    fun showTapSheet(
        activity: Activity,
        file: File,
        settings: ApkSettings,
        palette: AppTheme.Palette,
        font: Typeface,
        onShare: (File) -> Unit,
        onBrowse: (File) -> Unit,
        onExtract: (File) -> Unit,
        onRefresh: () -> Unit,
    ) {
        val cached = ApkRowCache.peek(file.path, file.lastModified(), file.length())
        val title = cached?.label?.let { "$it (${file.name})" } ?: file.name
        AppTheme.dialogBuilder(activity)
            .setTitle(title)
            .setItems(
                arrayOf(
                    activity.getString(R.string.apk_info),
                    activity.getString(R.string.apk_install),
                    activity.getString(R.string.apk_browse_contents),
                    activity.getString(R.string.apk_extract),
                    activity.getString(R.string.common_share),
                ),
            ) { _, which ->
                when (which) {
                    0 -> showInfo(activity, file, settings, palette, font, onShare, onRefresh)
                    1 -> startInstall(activity, file, settings, palette, font, onShare, onRefresh)
                    2 -> onBrowse(file)
                    3 -> onExtract(file)
                    else -> onShare(file)
                }
            }
            .setNegativeButton(activity.getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    /** C5: Options when tapping a `.zip`, `.jar` or `.aar` archive. */
    fun showArchiveSheet(
        activity: Activity,
        file: File,
        onBrowse: (File) -> Unit,
        onExtract: (File) -> Unit,
        onHex: (File) -> Unit,
        onOpenWith: (File) -> Unit,
        onShare: (File) -> Unit,
    ) {
        AppTheme.dialogBuilder(activity)
            .setTitle(file.name)
            .setItems(
                arrayOf(
                    activity.getString(R.string.apk_browse_contents),
                    activity.getString(R.string.apk_extract),
                    activity.getString(R.string.apk_hex_viewer),
                    activity.getString(R.string.apk_open_with),
                    activity.getString(R.string.common_share),
                ),
            ) { _, which ->
                when (which) {
                    0 -> onBrowse(file)
                    1 -> onExtract(file)
                    2 -> onHex(file)
                    3 -> onOpenWith(file)
                    else -> onShare(file)
                }
            }
            .setNegativeButton(activity.getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    /**
     * C5: Prompts where to extract [archive] (or [onlySubPath] inside it) and which clash policy to use, then extracts
     * off the main thread with zip-slip & zip-bomb limits and Cancel support.
     */
    fun extractArchive(
        activity: Activity,
        archive: File,
        currentFolder: File,
        settings: ApkSettings,
        onlySubPath: String? = null,
        onRefresh: () -> Unit,
    ) {
        val defaultDir = if (settings.extractFolder.isNotBlank()) {
            File(settings.extractFolder, archive.nameWithoutExtension)
        } else if (onlySubPath != null) {
            currentFolder
        } else {
            File(currentFolder, archive.nameWithoutExtension)
        }
        val pad = dp(activity, 18)
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, dp(activity, 8), pad, dp(activity, 4))
        }
        box.addView(TextView(activity).apply { text = activity.getString(R.string.apk_destination_folder); textSize = 12f })
        val folderInput = EditText(activity).apply {
            setText(defaultDir.absolutePath)
            setSingleLine()
            textSize = 14f
        }
        box.addView(folderInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        box.addView(
            TextView(activity).apply {
                text = activity.getString(R.string.apk_overwrite_note)
                textSize = 12f
                setPadding(0, dp(activity, 10), 0, dp(activity, 4))
            },
        )

        if (ArchiveNames.detect(archive.name)?.kind == ArchiveKind.RAR) {
            box.addView(
                TextView(activity).apply {
                    text = activity.getString(R.string.apk_rar_experimental)
                    textSize = 13f
                    setTextColor(AppTheme.palette(activity).accent)
                    setPadding(0, dp(activity, 6), 0, 0)
                },
            )
        }

        val what = onlySubPath?.trimEnd('/')?.substringAfterLast('/') ?: archive.name
        AppTheme.dialogBuilder(activity)
            .setTitle(activity.getString(R.string.apk_extract_title, what))
            .setView(box)
            .setPositiveButton(activity.getString(R.string.apk_extract)) { _, _ ->
                val targetPath = folderInput.text.toString().trim()
                if (targetPath.isEmpty()) {
                    toast(activity, activity.getString(R.string.apk_choose_dest))
                    return@setPositiveButton
                }
                val destDir = File(targetPath)
                val limits = ArchiveBrowser.BombLimits(
                    maxTotalBytes = settings.zipBombMaxMb.toLong() * 1024L * 1024L,
                    maxEntries = settings.zipBombMaxEntries,
                )
                fun run(limits: ArchiveBrowser.BombLimits) {
                    val stop = AtomicBoolean(false)
                    val progress = JobProgress()
                    val release = com.whatcode.processes.AppProcesses.task(activity.getString(R.string.apk_extracting_task, what), destDir.path) { stop.set(true) }
                    val busy = BusyDialog(activity, ui, activity.getString(R.string.apk_extracting_ellipsis, what)) { stop.set(true) }.withHide()
                    busy.watch(progress)
                    busy.start()
                    Thread {
                        var summary: ArchiveBrowser.ExtractSummary? = null
                        var error: String? = null
                        var bomb = false
                        try {
                            summary = JoinCache.watch(progress, { stop.get() }) { ArchiveBrowser.extract(
                                archiveFile = archive,
                                destDir = destDir,
                                onlySubPath = onlySubPath,
                                limits = limits,
                                cancelled = { stop.get() },
                                onClash = { query -> askOverwrite(activity, query, stop) },
                                progress = progress,
                                password = ArchivePasswords.get(archive),
                                onPassword = { wrong ->
                                    ArchiveDialogs.askPasswordBlocking(activity, archive.name, wrong, stop)?.also { ArchivePasswords.remember(archive, it) }
                                },
                            ) }
                        } catch (_: JoinCancelledException) {
                            summary = ArchiveBrowser.ExtractSummary(0, 0, 0, cancelled = true)
                        } catch (e: PasswordException) {
                            error = activity.getString(R.string.apk_extract_stopped, e.message.orEmpty())
                        } catch (e: SecurityException) {
                            bomb = e is ArchiveBrowser.BombException
                            error = e.message ?: activity.getString(R.string.apk_blocked_unsafe)
                        } catch (e: Exception) {
                            error = e.message ?: activity.getString(R.string.apk_extract_failed)
                        } finally {
                            release()
                        }
                        ui.post {
                            busy.end()
                            if (!alive(activity)) return@post
                            val done = summary
                            when {
                                bomb -> askExtractAnyway(activity, error!!) { run(limits.copy(maxRatio = Long.MAX_VALUE)) }
                                error != null -> toast(activity, error!!)
                                done == null -> Unit
                                done.error != null -> {
                                    toast(activity, activity.getString(R.string.apk_stopped_after, done.filesExtracted, done.error))
                                    onRefresh()
                                }
                                done.cancelled -> {
                                    toast(activity, activity.getString(R.string.apk_cancelled_after, done.filesExtracted))
                                    onRefresh()
                                }
                                else -> {
                                    val sizeStr = ExplorerSort.sizeLabel(done.bytesExtracted, decimal = false)
                                    val notes = listOfNotNull(
                                        done.skipped.takeIf { it > 0 }?.let { activity.getString(R.string.apk_skipped_count, it) },
                                        done.blocked.takeIf { it > 0 }?.let { activity.getString(R.string.apk_unsafe_count, it) },
                                    )
                                    val note = if (notes.isEmpty()) "" else " (${notes.joinToString(", ")})"
                                    toast(activity, activity.getString(R.string.apk_extracted_summary, done.filesExtracted, sizeStr, note, JobSpeed.suffix(done.filesExtracted, done.elapsedMs)))
                                    onRefresh()
                                }
                            }
                        }
                    }.start()
                }
                run(limits)
            }
            .setNegativeButton(activity.getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    /** Shown when the zip bomb test refuses an archive; [onExtract] runs it again without that test. */
    private fun askExtractAnyway(activity: Activity, reason: String, onExtract: () -> Unit) {
        AppTheme.dialogBuilder(activity)
            .setMessage(activity.applicationContext.ui(reason))
            .setPositiveButton(activity.getString(R.string.apk_extract_anyway)) { _, _ -> onExtract() }
            .setNegativeButton(activity.getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    /**
     * The "Overwrite file?" box, asked from the extracting thread, which waits here for the answer: the file already in
     * the folder against the one from the archive (size and date), "Apply to all files", and Cancel, Rename, Skip or
     * Replace. If the screen goes away or the job is stopped while it waits, that counts as Cancel.
     */
    private fun askOverwrite(activity: Activity, query: ArchiveBrowser.ClashQuery, stop: AtomicBoolean): ArchiveBrowser.ClashAnswer {
        val latch = CountDownLatch(1)
        var answer = ArchiveBrowser.ClashAnswer(ArchiveBrowser.ClashAction.CANCEL)
        var shown: AlertDialog? = null
        ui.post {
            if (!alive(activity)) {
                latch.countDown()
                return@post
            }
            val palette = AppTheme.palette(activity)
            val pad = dp(activity, 20)
            val box = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(pad, dp(activity, 4), pad, 0)
            }
            fun line(text: String, muted: Boolean = false, topDp: Int = 0) = box.addView(
                TextView(activity).apply {
                    this.text = context.ui(text)
                    textSize = 14f
                    setTextColor(if (muted) palette.muted else palette.text)
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(activity, topDp) },
            )
            fun facts(size: Long, time: Long) {
                val sizeText = if (size >= 0) ExplorerSort.sizeLabel(size, decimal = false) else activity.getString(R.string.apk_unknown)
                val timeText = if (time > 0) DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(time)) else activity.getString(R.string.apk_unknown)
                line(activity.getString(R.string.apk_size_label, sizeText), muted = true)
                line(activity.getString(R.string.apk_mtime_label, timeText), muted = true)
            }
            line(activity.getString(R.string.apk_file_exists, query.path))
            line(activity.getString(R.string.apk_existing_file), topDp = 8)
            facts(query.oldSize, query.oldTime)
            line(activity.getString(R.string.apk_replace_with), topDp = 8)
            facts(query.newSize, query.newTime)
            val all = CheckBox(activity).apply {
                text = activity.getString(R.string.apk_apply_all)
                setTextColor(palette.text)
                buttonTintList = android.content.res.ColorStateList.valueOf(palette.accent)
                textSize = 14f
            }
            box.addView(all, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(activity, 8) })
            val dialog = AppTheme.dialogBuilder(activity).setTitle(activity.getString(R.string.apk_overwrite_title)).setView(box).setCancelable(false).create()
            val row = LinearLayout(activity).apply { gravity = Gravity.END }
            fun choice(label: String, action: ArchiveBrowser.ClashAction, color: Int) = row.addView(
                TextView(activity).apply {
                    text = label.uppercase()
                    textSize = 13f
                    setTextColor(color)
                    setPadding(dp(activity, 10), dp(activity, 14), dp(activity, 10), dp(activity, 14))
                    setOnClickListener {
                        answer = ArchiveBrowser.ClashAnswer(action, all.isChecked)
                        dialog.dismiss()
                        latch.countDown()
                    }
                },
            )
            choice(activity.getString(R.string.common_cancel), ArchiveBrowser.ClashAction.CANCEL, palette.muted)
            choice(activity.getString(R.string.common_rename), ArchiveBrowser.ClashAction.RENAME, palette.accent)
            choice(activity.getString(R.string.apk_skip), ArchiveBrowser.ClashAction.SKIP, palette.accent)
            choice(activity.getString(R.string.apk_replace), ArchiveBrowser.ClashAction.REPLACE, palette.accent)
            box.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            shown = dialog
            dialog.show()
            AppTheme.styleDialog(dialog, activity)
        }
        while (!latch.await(300, TimeUnit.MILLISECONDS)) {
            if (!alive(activity) || stop.get()) {
                ui.post { runCatching { shown?.dismiss() } }
                return ArchiveBrowser.ClashAnswer(ArchiveBrowser.ClashAction.CANCEL)
            }
        }
        return answer
    }

    /** C2 + C3: Reads the APK off the main thread and opens its detailed info, comparison and warnings. */
    fun showInfo(
        activity: Activity,
        file: File,
        settings: ApkSettings,
        palette: AppTheme.Palette,
        font: Typeface,
        onShare: (File) -> Unit,
        onRefresh: () -> Unit,
    ) {
        loadReport(activity, file, needHashes = true, settings = settings) { report ->
            if (report == null) {
                toast(activity, activity.getString(R.string.apk_cannot_read, file.name))
                return@loadReport
            }
            showReportDialog(activity, file, report, settings, palette, font, onShare, onRefresh)
        }
    }

    /** C3 + C4: Checks package comparison / confirmation, requests install permission if needed, and starts PackageInstaller. */
    fun startInstall(
        activity: Activity,
        file: File,
        settings: ApkSettings,
        palette: AppTheme.Palette,
        font: Typeface,
        onShare: (File) -> Unit,
        onRefresh: () -> Unit,
    ) {
        loadReport(activity, file, needHashes = false, settings = settings) { report ->
            if (report == null) {
                toast(activity, activity.getString(R.string.apk_cannot_read, file.name))
                return@loadReport
            }
            val warnDown = settings.warnDowngrade && report.compare.relation == ApkCompare.Relation.DOWNGRADE
            val warnSig = settings.warnSignature && report.compare.signatureDiffers
            if (settings.confirmInstall || warnDown || warnSig) {
                confirmInstallDialog(activity, file, report, settings, palette, font, onShare, onRefresh)
            } else {
                launchInstaller(activity, file, report, settings, onRefresh)
            }
        }
    }

    private fun loadReport(
        activity: Activity,
        file: File,
        needHashes: Boolean,
        settings: ApkSettings,
        onDone: (ApkInspector.Report?) -> Unit,
    ) {
        val cancelled = AtomicBoolean(false)
        val busy = BusyDialog(activity, ui, activity.getString(R.string.apk_reading_ellipsis, file.name)) { cancelled.set(true) }
        busy.start()
        Thread {
            val report = ApkInspector.inspect(
                context = activity.applicationContext,
                file = file,
                needSha256 = needHashes && settings.showSha256,
                needMd5 = needHashes && settings.showMd5,
                cancelled = { cancelled.get() },
            )
            ui.post {
                busy.end()
                if (alive(activity) && !cancelled.get()) onDone(report)
            }
        }.start()
    }

    private fun showReportDialog(
        activity: Activity,
        file: File,
        r: ApkInspector.Report,
        settings: ApkSettings,
        palette: AppTheme.Palette,
        font: Typeface,
        onShare: (File) -> Unit,
        onRefresh: () -> Unit,
    ) {
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 8))
        }
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        r.icon?.let { drawable ->
            val iconSize = dp(activity, 44)
            header.addView(
                ImageView(activity).apply { setImageDrawable(drawable) },
                LinearLayout.LayoutParams(iconSize, iconSize).apply { marginEnd = dp(activity, 12) }
            )
        }
        val titleCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(
            TextView(activity).apply {
                text = r.appName
                setTextColor(palette.text)
                textSize = 16f
                typeface = Typeface.create(font, Typeface.BOLD)
            }
        )
        titleCol.addView(
            TextView(activity).apply {
                text = "${r.packageName}  ·  ${r.versionName ?: "?"} (${r.versionCode})"
                setTextColor(palette.muted)
                textSize = 12f
            }
        )
        header.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        body.addView(header)

        addComparisonBanner(activity, body, r, settings, palette)

        val details = ApkInspector.formatDetails(r)
        val detailsView = TextView(activity).apply {
            text = details
            typeface = font
            setTextColor(palette.text)
            textSize = 12f
            setTextIsSelectable(true)
            setPadding(0, dp(activity, 10), 0, 0)
        }
        body.addView(detailsView)

        val scroll = ScrollView(activity).apply { addView(body) }
        AppTheme.dialogBuilder(activity)
            .setTitle(activity.getString(R.string.apk_info))
            .setView(scroll)
            .setPositiveButton(activity.getString(R.string.apk_install)) { _, _ ->
                if (settings.warnSignature && r.compare.signatureDiffers ||
                    (settings.warnDowngrade && r.compare.relation == ApkCompare.Relation.DOWNGRADE)
                ) {
                    confirmInstallDialog(activity, file, r, settings, palette, font, onShare, onRefresh)
                } else {
                    launchInstaller(activity, file, r, settings, onRefresh)
                }
            }
            .setNeutralButton(activity.getString(R.string.common_copy)) { _, _ ->
                val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText(activity.getString(com.whatcode.R.string.sc_clip_apk), details))
                toast(activity, activity.getString(R.string.apk_info_copied))
            }
            .setNegativeButton(activity.getString(R.string.common_close), null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    private fun confirmInstallDialog(
        activity: Activity,
        file: File,
        r: ApkInspector.Report,
        settings: ApkSettings,
        palette: AppTheme.Palette,
        font: Typeface,
        onShare: (File) -> Unit,
        onRefresh: () -> Unit,
    ) {
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 8))
        }
        box.addView(
            TextView(activity).apply {
                text = activity.getString(com.whatcode.R.string.sc_apk_version, r.appName, r.packageName, r.versionName ?: "?", r.versionCode.toString())
                setTextColor(palette.text)
                textSize = 14f
                typeface = font
            }
        )
        addComparisonBanner(activity, box, r, settings, palette)
        AppTheme.dialogBuilder(activity)
            .setTitle(activity.getString(R.string.apk_install_confirm_title, file.name))
            .setView(box)
            .setPositiveButton(activity.getString(R.string.apk_install)) { _, _ ->
                launchInstaller(activity, file, r, settings, onRefresh)
            }
            .setNeutralButton(activity.getString(R.string.apk_info)) { _, _ ->
                showInfo(activity, file, settings, palette, font, onShare, onRefresh)
            }
            .setNegativeButton(activity.getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, activity) }
    }

    private fun addComparisonBanner(
        activity: Activity,
        parent: LinearLayout,
        r: ApkInspector.Report,
        settings: ApkSettings,
        palette: AppTheme.Palette,
    ) {
        val cmp = r.compare
        val summary = when (cmp.relation) {
            ApkCompare.Relation.UPDATE -> activity.getString(R.string.apk_cmp_update, cmp.installedVersion ?: "?", cmp.installedCode, r.versionName ?: "?", r.versionCode)
            ApkCompare.Relation.SAME -> activity.getString(R.string.apk_cmp_same, cmp.installedVersion ?: "?", cmp.installedCode)
            ApkCompare.Relation.DOWNGRADE -> activity.getString(R.string.apk_cmp_downgrade, cmp.installedVersion ?: "?", cmp.installedCode, r.versionName ?: "?", r.versionCode)
            ApkCompare.Relation.UNKNOWN ->
                if (cmp.visibilityLimited) activity.getString(R.string.apk_cmp_visibility)
                else activity.getString(R.string.apk_cmp_not_installed)
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(activity, 10)
            setPadding(pad, pad, pad, pad)
            background = AppTheme.rounded(activity, palette.accentSoft, 8f, palette.outline)
        }
        box.addView(
            TextView(activity).apply {
                text = context.ui(summary)
                setTextColor(palette.text)
                textSize = 13f
            }
        )
        if (settings.warnSignature && cmp.signatureDiffers) {
            box.addView(
                TextView(activity).apply {
                    text = activity.getString(R.string.apk_warn_sig)
                    setTextColor(palette.accent)
                    textSize = 12f
                    setPadding(0, dp(activity, 4), 0, 0)
                }
            )
        }
        if (settings.warnDowngrade && cmp.relation == ApkCompare.Relation.DOWNGRADE) {
            box.addView(
                TextView(activity).apply {
                    text = activity.getString(R.string.apk_warn_downgrade)
                    setTextColor(palette.accent)
                    textSize = 12f
                    setPadding(0, dp(activity, 4), 0, 0)
                }
            )
        }
        parent.addView(
            box,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(activity, 10)
            }
        )
    }

    private fun launchInstaller(
        activity: Activity,
        file: File,
        r: ApkInspector.Report,
        settings: ApkSettings,
        onRefresh: () -> Unit,
    ) {
        val updater = Updater(activity)
        if (!updater.canInstall()) {
            UpdateController.promptInstallPermission(
                activity,
                activity.getString(R.string.apk_allow_unknown),
            )
            return
        }
        val busy = BusyDialog(activity, ui, activity.getString(R.string.apk_preparing_ellipsis, r.appName), null)
        busy.start()
        ApkInstallBus.listen { result ->
            ui.post {
                if (!alive(activity)) return@post
                ApkInstallBus.listen(null)
                if (!result.success) {
                    AppTheme.dialogBuilder(activity)
                        .setTitle(activity.getString(R.string.apk_install_failed_title))
                        .setMessage(result.message ?: activity.getString(R.string.apk_install_unfinished))
                        .setPositiveButton(activity.getString(R.string.apk_ok), null)
                        .show().also { AppTheme.styleDialog(it, activity) }
                    return@post
                }
                when (settings.afterInstall) {
                    ApkSettings.AfterInstall.ALWAYS -> {
                        Thread {
                            file.delete()
                            ui.post {
                                if (alive(activity)) {
                                    onRefresh()
                                    toast(activity, activity.getString(R.string.apk_installed_and_deleted, r.appName, file.name))
                                }
                            }
                        }.start()
                    }
                    ApkSettings.AfterInstall.ASK -> {
                        AppTheme.dialogBuilder(activity)
                            .setTitle(activity.getString(R.string.apk_installed_title, r.appName))
                            .setMessage(activity.getString(R.string.apk_delete_file_msg, file.name))
                            .setPositiveButton(activity.getString(R.string.common_delete)) { _, _ ->
                                Thread {
                                    file.delete()
                                    ui.post { if (alive(activity)) onRefresh() }
                                }.start()
                            }
                            .setNegativeButton(activity.getString(R.string.apk_keep), null)
                            .show().also { AppTheme.styleDialog(it, activity) }
                    }
                    ApkSettings.AfterInstall.NEVER -> toast(activity, activity.getString(R.string.apk_installed_only, r.appName))
                }
            }
            true
        }
        Thread {
            try {
                updater.installApk(
                    file = file,
                    packageNameHint = r.packageName,
                    source = InstallResultReceiver.SOURCE_APK,
                    apkPath = file.absolutePath,
                    apkLabel = r.appName,
                ) { done, total ->
                    ui.post { busy.update(done, total) }
                }
                ui.post { busy.end() }
            } catch (e: Exception) {
                ui.post {
                    ApkInstallBus.listen(null)
                    busy.end()
                    toast(activity, activity.getString(R.string.apk_installer_error, e.message ?: e.javaClass.simpleName))
                }
            }
        }.start()
    }
}
