package com.whatcode.plugins.runtime

/** What a line of a plugin's log is about; the log screen filters by it. */
enum class LogKind(val label: String) {
    /** What the plugin wrote with `console` or `whatcode.log`. */
    CONSOLE("Console"),

    /** An error the plugin threw, or a promise it left rejected. */
    ERROR("Errors"),

    /** A call that was turned away because a permission was missing, switched off or not approved. */
    DENIED("Denied"),

    /** The plugin was stopped because it went over a limit. */
    LIMIT("Limits"),

    /** A before-hook that did not answer in time and was skipped. */
    HOOK("Hooks"),

    /** What the app did to the plugin: started, stopped, could not start. */
    SYSTEM("App"),
}

enum class LogLevel { DEBUG, INFO, WARN, ERROR;

    companion object {
        fun of(word: String?): LogLevel = when (word) {
            "debug" -> DEBUG
            "warn" -> WARN
            "error" -> ERROR
            else -> INFO
        }
    }
}

class LogEntry(val time: Long, val kind: LogKind, val level: LogLevel, val text: String)

/**
 * The log of every plugin, kept in memory for as long as the app runs: each plugin has its own list, the oldest lines
 * go when it is full, and a line is cut when it is long, so that a plugin that writes a lot cannot fill the memory
 * of the app. Any thread may add. No Android here (unit tested).
 */
class PluginLogs(
    private val capacity: Int = 500,
    private val maxChars: Int = 4000,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val lists = HashMap<String, ArrayDeque<LogEntry>>()

    /** Goes up with every change, so that a screen can tell that there is something new to draw. */
    @Volatile
    var version: Long = 0
        private set

    @Synchronized
    fun add(plugin: String, kind: LogKind, level: LogLevel, text: String) {
        val list = lists.getOrPut(plugin) { ArrayDeque() }
        if (list.size >= capacity) list.removeFirst()
        val cut = if (text.length > maxChars) text.substring(0, maxChars) + "… (cut)" else text
        list.addLast(LogEntry(now(), kind, level, cut))
        version++
    }

    /** The lines of one plugin, oldest first. */
    @Synchronized
    fun entries(plugin: String): List<LogEntry> = lists[plugin]?.toList().orEmpty()

    /** How many lines of each kind (and, for [kind] null, in all). */
    @Synchronized
    fun count(plugin: String, kind: LogKind? = null): Int = lists[plugin]?.count { kind == null || it.kind == kind } ?: 0

    @Synchronized
    fun clear(plugin: String) {
        if (lists.remove(plugin) != null) version++
    }
}
