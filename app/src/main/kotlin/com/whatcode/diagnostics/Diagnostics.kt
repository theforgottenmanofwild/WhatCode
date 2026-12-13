package com.whatcode.diagnostics

import android.content.Context
import android.os.Build
import com.whatcode.ErrorLog
import com.whatcode.terminal.BuiltinEnv
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Gathers on the phone what [DiagnosticsReport] puts together, and writes the file that is shared. */
object Diagnostics {

    /** What the phone and the app are; also the head of the Environment check's result. */
    fun facts(context: Context): List<Pair<String, String>> = listOf(
        "Device" to "${Build.MANUFACTURER} ${Build.MODEL}",
        "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        "App version" to runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty().ifEmpty { "unknown" },
        "App targets API" to context.applicationInfo.targetSdkVersion.toString(),
        "ABIs" to Build.SUPPORTED_ABIS.joinToString(),
        "Alpine" to (BuiltinEnv.installedRelease(context) ?: "not installed"),
        "proot" to runCatching {
            context.assets.open("proot/VERSION").use { it.readBytes().toString(Charsets.UTF_8).trim() }
        }.getOrDefault("unknown"),
    )

    /** Remembers the latest result of the Environment check. A failure is only logged. */
    fun keepEnvCheck(context: Context, report: String) {
        runCatching { lastCheck(context).save(report, System.currentTimeMillis()) }
            .onFailure { ErrorLog.log(context, "Diagnostics", it) }
    }

    /** The whole report, secrets already taken out. Reads files, so call it off the main thread. */
    fun report(context: Context): String {
        val check = lastCheck(context).read()
        val log = ErrorLog.file(context).takeIf { it.isFile }?.readText()
        return DiagnosticsReport.build(
            madeAt = time(System.currentTimeMillis()),
            facts = facts(context),
            environmentCheck = check?.second,
            environmentCheckAt = check?.let { time(it.first) },
            errorLog = log,
        )
    }

    /** Writes [report] to the file that is handed to the app the person picks. */
    fun write(context: Context, report: String): File {
        val file = File(context.cacheDir, "diagnostics/whatcode-diagnostics.txt")
        file.parentFile?.mkdirs()
        file.writeText(report)
        return file
    }

    private fun lastCheck(context: Context) = LastEnvCheck(File(context.filesDir, "diagnostics/last_env_check.txt"))

    private fun time(millis: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(millis))
}
