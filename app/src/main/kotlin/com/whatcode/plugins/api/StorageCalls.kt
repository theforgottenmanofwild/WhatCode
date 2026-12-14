package com.whatcode.plugins.api

import com.whatcode.plugins.PluginConfig
import com.whatcode.plugins.data.PluginData

/**
 * The calls on what a plugin keeps for itself: `whatcode.storage` and `whatcode.config`. They need no permission,
 * since nothing of the person's or of the app is reached. No Android here (unit tested).
 */
object StorageCalls {

    fun handles(method: String): Boolean = method.startsWith("storage.") || method.startsWith("config.")

    fun run(method: String, args: Any?, data: PluginData, config: PluginConfig): ApiResult {
        val map = args as? Map<*, *> ?: emptyMap<Any, Any?>()
        val key = map["key"] as? String
        val noKey = ApiResult.invalid("\"key\" must be text.")
        return when (method) {
            "storage.get" -> if (key == null) noKey else ApiResult.Ok(data.get(key))
            "storage.set" -> when {
                key == null -> noKey
                !PluginData.validKey(key) -> ApiResult.invalid("A key is from 1 to ${PluginData.MAX_KEY_CHARS} characters, with no control characters.")
                "value" !in map -> ApiResult.invalid("There is no value to keep. Use storage.delete to remove a key.")
                else -> data.set(key, map["value"])?.let { ApiResult.Err(ApiError.QUOTA_EXCEEDED, it) } ?: ApiResult.Ok()
            }
            "storage.delete" -> if (key == null) noKey else ApiResult.Ok(data.delete(key))
            "storage.keys" -> ApiResult.Ok(data.keys(map["prefix"] as? String ?: ""))
            "storage.clear" -> ApiResult.Ok(data.clear())
            "config.get" -> when {
                key == null -> noKey
                else -> config.value(key)?.let { ApiResult.Ok(it) }
                    ?: ApiResult.Err(ApiError.NOT_DECLARED, "plugin.json declares no setting of that name.")
            }
            "config.all" -> ApiResult.Ok(config.all())
            "config.set" -> when {
                key == null -> noKey
                config.value(key) == null -> ApiResult.Err(ApiError.NOT_DECLARED, "plugin.json declares no setting of that name.")
                else -> config.set(key, map["value"])?.let { ApiResult.invalid(it) } ?: ApiResult.Ok()
            }
            else -> ApiResult.Err(ApiError.UNKNOWN_METHOD, "WhatCode has no call named \"${method.take(80)}\".")
        }
    }
}
