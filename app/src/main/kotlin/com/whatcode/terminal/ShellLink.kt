package com.whatcode.terminal

import java.io.Closeable

/**
 * A shell that is not the one in Termux, for example one on a server over SSH. The session reads its output and writes
 * what is typed. [open] and [read] block, so they are called off the main thread. No Android here.
 */
interface ShellLink : Closeable {
    /** Connects and starts the shell; throws when that does not work. Closes what an earlier call opened. */
    fun open(cols: Int, rows: Int)

    /** Reads output into [buffer]; -1 when the shell has ended. */
    fun read(buffer: ByteArray): Int

    fun write(bytes: ByteArray)

    fun resize(cols: Int, rows: Int)
}
