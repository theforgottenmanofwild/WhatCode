package com.whatcode.plugins.api

/** Shows and takes away the notifications of plugins. The app puts the plugin's name on every one. */
interface NotifySurface {
    /** Shows a notification, or replaces the one under [key]. Returns why it was not shown, or null when it was. */
    fun post(plugin: String, pluginName: String, key: String, title: String, text: String): String?

    fun cancel(plugin: String, key: String)
}

/** How often one plugin may show a notification: a gap between two, and a number in an hour. */
class NotificationLimiter(
    private val clock: () -> Long,
    private val gapMs: Long = GAP_MS,
    private val perHour: Int = PER_HOUR,
) {
    private val times = ArrayDeque<Long>()

    /** Returns why a notification may not be shown now, or null (and counts it) when it may. */
    @Synchronized
    fun take(): String? {
        val now = clock()
        while (times.isNotEmpty() && now - times.first() >= HOUR_MS) times.removeFirst()
        val last = times.lastOrNull()
        if (last != null && now - last < gapMs) return "A plugin can show one notification every ${gapMs / 1000} seconds."
        if (times.size >= perHour) return "A plugin can show $perHour notifications an hour."
        times.addLast(now)
        return null
    }

    companion object {
        const val GAP_MS = 5_000L
        const val PER_HOUR = 20
        private const val HOUR_MS = 3_600_000L
    }
}

/** `whatcode.notifications.post` and `cancel`. No Android here (unit tested). */
object NotificationCalls {

    const val PERMISSION = "notifications.post"
    const val MAX_TITLE = 80
    const val MAX_TEXT = 300
    const val MAX_KEY = 40
    const val DEFAULT_KEY = "default"

    fun handles(method: String) = method == "notifications.post" || method == "notifications.cancel"

    private fun plain(s: String) = s.none { it < ' ' && it != '\n' || it == '\u007F' }

    fun run(
        method: String, args: Any?, plugin: String, pluginName: String, surface: NotifySurface?, limiter: NotificationLimiter,
    ): ApiResult {
        val map = args as? Map<*, *> ?: emptyMap<Any, Any?>()
        val key = when (val k = map["key"]) {
            null -> DEFAULT_KEY
            is String -> if (k.length in 1..MAX_KEY && k.none { it <= ' ' || it == '\u007F' }) k else return ApiResult.invalid("\"key\" is 1 to $MAX_KEY characters with no spaces.")
            else -> return ApiResult.invalid("\"key\" must be text.")
        }
        if (surface == null) return ApiResult.Err(ApiError.UNAVAILABLE, "Notifications cannot be shown here.")
        return when (method) {
            "notifications.post" -> {
                val title = (map["title"] as? String)?.trim().orEmpty()
                val text = (map["text"] as? String)?.trim().orEmpty()
                if (title.isEmpty() || title.length > MAX_TITLE || !plain(title) || '\n' in title) {
                    return ApiResult.invalid("\"title\" is 1 to $MAX_TITLE characters on one line.")
                }
                if (text.length > MAX_TEXT || !plain(text)) return ApiResult.invalid("\"text\" is at most $MAX_TEXT characters.")
                limiter.take()?.let { return ApiResult.Err(ApiError.QUOTA_EXCEEDED, it) }
                surface.post(plugin, pluginName, key, title, text)?.let { ApiResult.Err(ApiError.UNAVAILABLE, it) } ?: ApiResult.Ok()
            }
            "notifications.cancel" -> {
                surface.cancel(plugin, key)
                ApiResult.Ok()
            }
            else -> ApiResult.Err(ApiError.UNKNOWN_METHOD, "WhatCode has no call of that name.")
        }
    }
}
