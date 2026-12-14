package com.whatcode.plugins.runtime

/** How an entry of the engine ended. The numbers are the status byte of the engine (js-engine/core/engine.h). */
enum class JsStatus {
    OK,
    /** The script threw, or could not be read. The engine goes on. */
    ERROR,
    /** The time limit was reached. The engine is stopped for good. */
    TIME,
    /** The memory limit was reached. The engine is stopped for good. */
    MEMORY,
    /** [JsEngine.interrupt] was called. The engine is stopped for good. */
    INTERRUPTED,
    /** One turn handed back more than the engine allows (4 MB). */
    OUTPUT;

    /** True for the endings after which the engine cannot be used again. */
    val stopsEngine: Boolean get() = this == TIME || this == MEMORY || this == INTERRUPTED

    companion object {
        fun of(code: Int): JsStatus = values().getOrElse(code) { ERROR }
    }
}

/** [text] is the error of [JsStatus.ERROR], and what the plugin wants done after a turn that went [JsStatus.OK]. */
class JsOutcome(val status: JsStatus, val text: String = "")

/**
 * One plugin's script engine: an isolated world with nothing in it but the language. Used by one thread at a time (the
 * one that runs the plugin), except [interrupt], which any thread may call. [close] is called from the same thread
 * that uses the engine, after the last entry has returned.
 */
interface JsEngine : AutoCloseable {

    /** Runs the prelude, which builds the plugin's world and gives back the function that [turn] talks to. */
    fun prepare(prelude: String, timeoutMs: Long): JsOutcome

    /** Runs one file of the plugin. */
    fun run(name: String, code: String, module: Boolean, timeoutMs: Long): JsOutcome

    /** Delivers a batch of messages (an empty text delivers none), then returns what the plugin wants done. */
    fun turn(input: String, timeoutMs: Long): JsOutcome

    /** Stops the entry that is running, and every later one. Safe from any thread, and after [close]. */
    fun interrupt()

    fun memoryUsed(): Long

    override fun close()
}

/** Makes the engine of a plugin; null when the engine cannot be had on this device. */
fun interface JsEngineFactory {
    fun create(limits: PluginLimits): JsEngine?
}

/** The engine of js-engine/, through JNI. */
class NativeJsEngine private constructor(private var handle: Long) : JsEngine {

    private val lock = Any()

    override fun prepare(prelude: String, timeoutMs: Long) = decode(JsNative.prepare(handle, prelude.toByteArray(), timeoutMs))

    override fun run(name: String, code: String, module: Boolean, timeoutMs: Long) =
        decode(JsNative.run(handle, code.toByteArray(), name.toByteArray(), module, timeoutMs))

    override fun turn(input: String, timeoutMs: Long) = decode(JsNative.turn(handle, input.toByteArray(), timeoutMs))

    override fun interrupt() {
        synchronized(lock) { if (handle != 0L) JsNative.interrupt(handle) }
    }

    override fun memoryUsed(): Long = synchronized(lock) { if (handle != 0L) JsNative.memoryUsed(handle) else 0L }

    override fun close() {
        synchronized(lock) {
            if (handle == 0L) return
            JsNative.destroy(handle)
            handle = 0L
        }
    }

    private fun decode(answer: ByteArray): JsOutcome {
        if (answer.isEmpty()) return JsOutcome(JsStatus.ERROR, "The engine gave no answer.")
        return JsOutcome(JsStatus.of(answer[0].toInt()), String(answer, 1, answer.size - 1, Charsets.UTF_8))
    }

    companion object : JsEngineFactory {

        /** Whether the engine's library can be loaded here. Loading the class loads the library; nothing native is called. */
        val available: Boolean by lazy {
            try {
                Class.forName(JsNative::class.java.name)
                true
            } catch (e: LinkageError) {
                false
            }
        }

        override fun create(limits: PluginLimits): JsEngine? {
            if (!available) return null
            val handle = JsNative.create(limits.memoryBytes, PluginLimits.STACK_BYTES)
            return if (handle == 0L) null else NativeJsEngine(handle)
        }
    }
}
