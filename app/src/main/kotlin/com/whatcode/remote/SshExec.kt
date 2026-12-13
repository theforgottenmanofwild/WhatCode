package com.whatcode.remote

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.Session
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream

/** Runs commands on a server over a logged-in SSH session, with no terminal. Not unit tested: it needs a server. */
object SshExec {

    /** What a command printed and how it ended ([exit] is -1 when it did not end in time). */
    class Result(val exit: Int, val output: String)

    /** A program running on the server, with what it writes as [input] and what it reads as [output]. Closing it ends the session too. */
    class Running(
        val input: InputStream,
        val output: OutputStream,
        private val channel: ChannelExec,
        private val session: Session,
    ) : Closeable {
        override fun close() {
            runCatching { channel.disconnect() }
            runCatching { session.disconnect() }
        }
    }

    /** Starts [command] on [session] and returns at once; the program stays until it ends or [Running.close]. */
    fun start(session: Session, command: String): Running {
        try {
            val channel = session.openChannel("exec") as ChannelExec
            channel.setCommand(command)
            channel.setPty(false)
            val input = channel.inputStream
            val output = channel.outputStream
            channel.connect(RemoteClient.CONNECT_TIMEOUT_MS)
            return Running(input, output, channel, session)
        } catch (e: Exception) {
            throw RemoteException(RemoteErrors.map(e, session.host), e)
        }
    }

    /** Runs [command] to its end, for at most [timeoutMs], and returns what it printed (the first 64 KB). */
    fun run(session: Session, command: String, timeoutMs: Long): Result {
        val channel = try {
            session.openChannel("exec") as ChannelExec
        } catch (e: Exception) {
            throw RemoteException(RemoteErrors.map(e, session.host), e)
        }
        try {
            channel.setCommand(command)
            channel.setPty(false)
            channel.setErrStream(null)
            val input = channel.inputStream
            channel.connect(RemoteClient.CONNECT_TIMEOUT_MS)
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(2048)
            val end = System.currentTimeMillis() + timeoutMs
            while (true) {
                while (input.available() > 0) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (out.size() < MAX_OUTPUT) out.write(buffer, 0, n)
                }
                if (channel.isClosed) break
                if (System.currentTimeMillis() >= end) return Result(-1, out.toString("UTF-8"))
                Thread.sleep(20)
            }
            return Result(channel.exitStatus, out.toString("UTF-8"))
        } catch (e: RemoteException) {
            throw e
        } catch (e: Exception) {
            throw RemoteException(RemoteErrors.map(e, session.host), e)
        } finally {
            runCatching { channel.disconnect() }
        }
    }

    private const val MAX_OUTPUT = 64 * 1024
}
