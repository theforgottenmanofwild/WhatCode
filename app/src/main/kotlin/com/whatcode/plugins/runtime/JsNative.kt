package com.whatcode.plugins.runtime

/**
 * The entry points of the script engine in js-engine/ (libwcjs.so). Only [NativeJsEngine] calls them. An answer is one
 * byte, the status, followed by the text of the result.
 */
object JsNative {

    init {
        // The tests that run the real engine on a computer name the library by its path.
        val path = System.getProperty("wcjs.path")
        if (path != null) System.load(path) else System.loadLibrary("wcjs")
    }

    @JvmStatic external fun create(memory: Long, stack: Long): Long

    @JvmStatic external fun prepare(handle: Long, code: ByteArray, timeout: Long): ByteArray

    @JvmStatic external fun run(handle: Long, code: ByteArray, name: ByteArray, module: Boolean, timeout: Long): ByteArray

    @JvmStatic external fun turn(handle: Long, input: ByteArray, timeout: Long): ByteArray

    /** The one entry that may be called from any thread. */
    @JvmStatic external fun interrupt(handle: Long)

    @JvmStatic external fun memoryUsed(handle: Long): Long

    @JvmStatic external fun destroy(handle: Long)
}
