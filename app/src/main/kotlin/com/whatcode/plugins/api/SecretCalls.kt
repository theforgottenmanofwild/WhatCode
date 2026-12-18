package com.whatcode.plugins.api

import com.whatcode.lsp.Json
import com.whatcode.remote.SecretLock
import java.io.File
import java.io.IOException

/**
 * The secrets of one plugin, each locked with [lock] (in the app, a key that never leaves the phone's keystore) before
 * it is written to `secrets.json` in the plugin's folder. They are kept apart from the plugin's storage, so a backup or
 * a sync never carries them, and they go with the plugin when it is removed. Only the plugin that kept a secret is
 * ever handed it back. No Android here (unit tested).
 */
class PluginSecrets(private val dir: File, private val lock: SecretLock) {

    private val file = File(dir, FILE)

    private fun load(): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        if (!file.isFile) return out
        try {
            val items = (Json.parse(file.readText()) as? Map<*, *>)?.get("items") as? Map<*, *> ?: return out
            for ((k, v) in items) if (k is String && v is String) out[k] = v
        } catch (e: Json.ParseException) {
            // A damaged file holds nothing that can be used.
        } catch (e: IOException) {
        }
        return out
    }

    /** The secret under [key], or null when there is none or it cannot be unlocked (the phone's key changed). */
    @Synchronized
    fun get(key: String): String? = load()[key]?.let { lock.open(it)?.toString(Charsets.UTF_8) }

    /** Returns why [value] was refused, or null when it is kept. */
    @Synchronized
    fun set(key: String, value: String): String? {
        if (!validKey(key)) return "A key is from 1 to $MAX_KEY characters, with no control characters."
        if (value.length > MAX_VALUE) return "A secret can be at most $MAX_VALUE characters."
        val items = load()
        if (key !in items && items.size >= MAX_KEYS) return "A plugin can keep at most $MAX_KEYS secrets."
        items[key] = lock.lock(value.toByteArray(Charsets.UTF_8))
        return save(items)
    }

    /** True when there was a secret to delete. */
    @Synchronized
    fun delete(key: String): Boolean {
        val items = load()
        if (items.remove(key) == null) return false
        save(items)
        return true
    }

    @Synchronized
    fun keys(): List<String> = load().keys.sorted()

    private fun save(items: Map<String, String>): String? = try {
        if (items.isEmpty()) {
            file.delete()
        } else {
            dir.mkdirs()
            val tmp = File(dir, "$FILE.tmp")
            tmp.writeText(Json.write(mapOf("format" to 1L, "items" to items.toSortedMap())))
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText())
                tmp.delete()
            }
        }
        null
    } catch (e: IOException) {
        "The secret could not be written."
    }

    companion object {
        const val FILE = "secrets.json"
        const val MAX_KEYS = 50
        const val MAX_KEY = 100
        const val MAX_VALUE = 16_000

        fun validKey(key: String) = key.length in 1..MAX_KEY && key.none { it < ' ' || it == '\u007F' }
    }
}

/** `whatcode.secrets.get`, `set`, `delete` and `keys`. No Android here (unit tested). */
object SecretCalls {

    const val PERMISSION = "secrets"

    fun handles(method: String) = method.startsWith("secrets.")

    fun run(method: String, args: Any?, secrets: PluginSecrets?): ApiResult {
        if (secrets == null) return ApiResult.Err(ApiError.UNAVAILABLE, "Secrets cannot be kept here.")
        val map = args as? Map<*, *> ?: emptyMap<Any, Any?>()
        val key = map["key"] as? String
        val noKey = ApiResult.invalid("\"key\" must be text.")
        return when (method) {
            "secrets.get" -> if (key == null) noKey else ApiResult.Ok(secrets.get(key))
            "secrets.set" -> when {
                key == null -> noKey
                !PluginSecrets.validKey(key) -> ApiResult.invalid("A key is from 1 to ${PluginSecrets.MAX_KEY} characters, with no control characters.")
                map["value"] !is String -> ApiResult.invalid("\"value\" must be text.")
                else -> secrets.set(key, map["value"] as String)?.let { ApiResult.Err(ApiError.QUOTA_EXCEEDED, it) } ?: ApiResult.Ok()
            }
            "secrets.delete" -> if (key == null) noKey else ApiResult.Ok(secrets.delete(key))
            "secrets.keys" -> ApiResult.Ok(secrets.keys())
            else -> ApiResult.Err(ApiError.UNKNOWN_METHOD, "WhatCode has no call of that name.")
        }
    }
}
