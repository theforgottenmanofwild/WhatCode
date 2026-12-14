package com.whatcode.plugins.dev

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.whatcode.ErrorLog
import com.whatcode.plugins.PluginHub
import com.whatcode.plugins.PluginManifestFile
import com.whatcode.plugins.PluginReviewActivity
import com.whatcode.plugins.StageResult
import com.whatcode.plugins.runtime.LogKind
import com.whatcode.plugins.runtime.PluginRunner
import com.whatcode.ui.AppTheme
import java.io.File
import java.util.concurrent.Executors

/**
 * Developer mode on the device: the file explorer's "Load as plugin" on a folder, and reading a developer plugin's
 * folder again when a file in it is saved. The rules are in [PluginDev], [PluginFolder] and [PluginTemplate] (unit
 * tested); this only asks, runs them away from the screen's thread and shows what came of it.
 */
object PluginDevHost {

    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** One worker, so that two reads of the same folder never overlap. */
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "plugin-dev").apply { isDaemon = true } }

    /**
     * A file at [path] was saved in the editor: every developer plugin whose folder holds it is read again. What came of
     * it goes to the plugin's log. Call it from the screen's thread.
     */
    fun saved(context: Context, runner: PluginRunner, path: String) {
        val ids = runner.devTargets(path)
        if (ids.isEmpty()) return
        reload(context, runner, ids) {}
    }

    /** Reads the folder of the developer plugin [id] again now; [done] runs on the screen's thread afterwards. */
    fun reloadNow(context: Context, runner: PluginRunner, id: String, done: () -> Unit) = reload(context, runner, listOf(id), done)

    private fun reload(context: Context, runner: PluginRunner, ids: List<String>, done: () -> Unit) {
        val app = context.applicationContext
        val store = PluginHub.store(app)
        worker.execute {
            val reloaded = ArrayList<String>()
            for (id in ids) {
                val result = try {
                    PluginDev.reload(store, id)
                } catch (e: Exception) {
                    ErrorLog.log(app, "Reload a plugin from its folder", e)
                    PluginDev.Reload.Failed("That did not work (${e.javaClass.simpleName}).")
                }
                PluginDev.logLine(result)?.let { (level, text) -> PluginHub.logs.add(id, LogKind.SYSTEM, level, text) }
                if (result is PluginDev.Reload.Done) reloaded.add(id)
            }
            main.post {
                reloaded.forEach { runner.reloaded(it) }
                done()
            }
        }
    }

    /**
     * "Load as plugin" on [folder]: a folder with a plugin.json goes to the review; one without it can be given the
     * template of a small plugin first. Nothing is installed without the review.
     */
    fun loadFolder(activity: Activity, folder: File) {
        if (File(folder, PluginManifestFile.NAME).isFile) link(activity, folder) else askTemplate(activity, folder)
    }

    private fun link(activity: Activity, folder: File) {
        Toast.makeText(activity, "Reading ${folder.name}…", Toast.LENGTH_SHORT).show()
        val app = activity.applicationContext
        worker.execute {
            var result: StageResult? = null
            var error: String? = null
            try {
                result = PluginDev.link(PluginHub.store(app), folder)
            } catch (e: Exception) {
                ErrorLog.log(app, "Load a plugin from a folder", e)
                error = "That did not work (${e.javaClass.simpleName})."
            }
            main.post {
                if (activity.isDestroyed) return@post
                val token = result?.staged?.token
                if (token != null) activity.startActivity(PluginReviewActivity.intentFor(activity, token))
                else problem(activity, "This folder was not loaded", error ?: result?.error ?: "It cannot be used as a plugin.")
            }
        }
    }

    private fun askTemplate(activity: Activity, folder: File) {
        val dialog = AppTheme.dialogBuilder(activity)
            .setTitle("Start a plugin here?")
            .setMessage(
                "There is no plugin.json in ${folder.name}. WhatCode can add the template of a small plugin to it: plugin.json, " +
                    "main.js, jsconfig.json and whatcode.d.ts (the definitions that an editor reads). Nothing that is already in " +
                    "the folder is changed. You see what the plugin asks for before it is installed.",
            )
            .setPositiveButton("Add the template") { _, _ -> create(activity, folder) }
            .setNegativeButton("Cancel", null)
            .create()
        dialog.show()
        AppTheme.styleDialog(dialog, activity)
    }

    private fun create(activity: Activity, folder: File) {
        val app = activity.applicationContext
        worker.execute {
            val made = try {
                PluginTemplate.create(folder, templateFiles(app))
            } catch (e: Exception) {
                ErrorLog.log(app, "Add the plugin template", e)
                PluginTemplate.Created(error = "That did not work (${e.javaClass.simpleName}).")
            }
            main.post {
                if (activity.isDestroyed) return@post
                if (made.error != null) problem(activity, "Nothing was added", made.error) else link(activity, folder)
            }
        }
    }

    /** The template's files (a flat folder in the assets) and the definitions, as [PluginTemplate.files] puts them. */
    private fun templateFiles(context: Context): Map<String, ByteArray> {
        val assets = context.assets
        val template = HashMap<String, ByteArray>()
        for (name in assets.list("plugin-sdk/template").orEmpty()) {
            assets.open("plugin-sdk/template/$name").use { template[name] = it.readBytes() }
        }
        val definitions = assets.open("plugin-sdk/${PluginTemplate.DEFINITIONS}").use { it.readBytes() }
        return PluginTemplate.files(template, definitions)
    }

    private fun problem(activity: Activity, title: String, message: String) {
        val dialog = AppTheme.dialogBuilder(activity).setTitle(title).setMessage(message).setPositiveButton("OK", null).create()
        dialog.show()
        AppTheme.styleDialog(dialog, activity)
    }
}
