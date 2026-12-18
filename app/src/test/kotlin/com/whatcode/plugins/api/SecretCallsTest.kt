package com.whatcode.plugins.api

import com.whatcode.remote.SecretLock
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SecretCallsTest {

    @get:Rule
    val folder = TemporaryFolder()

    private object Backwards : SecretLock {
        override fun lock(plain: ByteArray) = String(plain, Charsets.UTF_8).reversed()
        override fun open(locked: String) = locked.reversed().toByteArray(Charsets.UTF_8)
    }

    private val secrets by lazy { PluginSecrets(folder.newFolder(), Backwards) }

    private fun call(method: String, vararg args: Pair<String, Any?>) = SecretCalls.run(method, mapOf(*args), secrets)

    private fun value(result: ApiResult) = (result as ApiResult.Ok).value
    private fun code(result: ApiResult) = (result as ApiResult.Err).code

    @Test
    fun secretsAreKeptReadBackAndDeleted() {
        value(call("secrets.set", "key" to "a", "value" to "one"))
        assertEquals("one", value(call("secrets.get", "key" to "a")))
        assertEquals(listOf("a"), value(call("secrets.keys")))
        assertEquals(true, value(call("secrets.delete", "key" to "a")))
        assertEquals(null, value(call("secrets.get", "key" to "a")))
    }

    @Test
    fun aBadKeyOrValueIsAnInvalidArgumentAndATooBigOneIsOverQuota() {
        assertEquals(ApiError.INVALID_ARGUMENT, code(call("secrets.set", "key" to "two\nlines", "value" to "x")))
        assertEquals(ApiError.INVALID_ARGUMENT, code(call("secrets.set", "key" to "", "value" to "x")))
        assertEquals(ApiError.INVALID_ARGUMENT, code(call("secrets.set", "key" to "k".repeat(PluginSecrets.MAX_KEY + 1), "value" to "x")))
        assertEquals(ApiError.INVALID_ARGUMENT, code(call("secrets.set", "key" to "a", "value" to 1L)))
        assertEquals(ApiError.INVALID_ARGUMENT, code(call("secrets.set", "value" to "x")))
        assertEquals(ApiError.QUOTA_EXCEEDED, code(call("secrets.set", "key" to "a", "value" to "x".repeat(PluginSecrets.MAX_VALUE + 1))))
        assertEquals(emptyList<String>(), value(call("secrets.keys")))
    }
}
