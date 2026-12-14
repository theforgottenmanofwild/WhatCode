package com.whatcode.plugins.api

/**
 * What every call of the `whatcode` API gives back, as a plugin sees it: `{ ok: true, value }` or
 * `{ ok: false, error: { code, message, permission? } }`. A call that is turned away never throws in the plugin, so that
 * a plugin can prepare for every case. No Android here (unit tested).
 */
sealed class ApiResult {

    class Ok(val value: Any? = null) : ApiResult()

    class Err(val code: String, val message: String, val permission: String? = null) : ApiResult()

    /** The result as the plain values that the plugin's world is sent. */
    fun toJson(): Map<String, Any?> = when (this) {
        is Ok -> mapOf("ok" to true, "value" to value)
        is Err -> mapOf(
            "ok" to false,
            "error" to buildMap<String, Any?> {
                put("code", code)
                put("message", message)
                if (permission != null) put("permission", permission)
            },
        )
    }

    companion object {
        fun denied(permission: String, message: String) = Err(ApiError.PERMISSION_DENIED, message, permission)
        fun invalid(message: String) = Err(ApiError.INVALID_ARGUMENT, message)
    }
}

/** The codes of [ApiResult.Err]. A plugin can compare with these; the TypeScript definitions list them too. */
object ApiError {
    /** The permission is not declared, is switched off, was not approved, or its scope is too narrow. */
    const val PERMISSION_DENIED = "permission_denied"

    /** An argument is missing or of the wrong kind. */
    const val INVALID_ARGUMENT = "invalid_argument"

    /** The thing asked for is not in the plugin's manifest (a command that plugin.json does not list). */
    const val NOT_DECLARED = "not_declared"

    /** What was asked for is not there right now (no file is open). */
    const val UNAVAILABLE = "unavailable"

    /** The file changed since the version the plugin named. */
    const val STALE = "stale"

    /** The file is open read-only. */
    const val READ_ONLY = "read_only"

    /** The plugin's own storage is full, or the value is too large for it. */
    const val QUOTA_EXCEEDED = "quota_exceeded"

    /** The app has no call of that name. */
    const val UNKNOWN_METHOD = "unknown_method"

    /** The app failed while doing it. */
    const val INTERNAL = "internal"
}
