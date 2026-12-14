package com.whatcode.plugins

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.whatcode.plugins.ui.SurfaceSink
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap

/**
 * Opens the screens of plugins over whatever screen of the app is in front, and hands data to the pages that are open.
 * A screen the person has just closed is not opened again at once, so a plugin cannot hold them in it.
 */
object PluginScreens : SurfaceSink {

    private const val REOPEN_AFTER_MS = 3_000L

    private val handler = Handler(Looper.getMainLooper())

    @Volatile
    private var front = WeakReference<Activity>(null)
    private val pages = ConcurrentHashMap<String, (Any?) -> Unit>()
    private val closed = ConcurrentHashMap<String, Long>()

    fun front(activity: Activity) {
        front = WeakReference(activity)
    }

    fun gone(activity: Activity) {
        if (front.get() === activity) front = WeakReference(null)
    }

    fun pageOpened(plugin: String, screen: String, deliver: (Any?) -> Unit) {
        pages["$plugin/$screen"] = deliver
    }

    fun closed(plugin: String, screen: String) {
        pages.remove("$plugin/$screen")
        closed["$plugin/$screen"] = SystemClock.elapsedRealtime()
    }

    override fun open(plugin: String, screen: String) {
        handler.post {
            val from = front.get() ?: return@post
            if (from.isFinishing || from.isDestroyed) return@post
            val left = closed["$plugin/$screen"]
            if (left != null && SystemClock.elapsedRealtime() - left < REOPEN_AFTER_MS) return@post
            if (from is PluginScreenActivity && from.shows(plugin, screen)) return@post
            from.startActivity(PluginScreenActivity.intentFor(from, plugin, screen))
        }
    }

    override fun toPage(plugin: String, screen: String, data: Any?): Boolean {
        val deliver = pages["$plugin/$screen"] ?: return false
        handler.post { deliver(data) }
        return true
    }
}
