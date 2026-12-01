package com.whatcode.remote

import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.Session
import com.whatcode.terminal.ShellLink
import java.io.InputStream
import java.io.OutputStream

/** A shell on a server over SSH, with the same host key check and login as SFTP. Not unit tested: it needs a server. */
class SshShellLink(
    private val connection: RemoteConnection,
    private val credentials: Credentials,
    private val trusted: String?,
) : ShellLink {
    private var session: Session? = null
    private var channel: ChannelShell? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null

    override fun open(cols: Int, rows: Int) {
        close()
        val s = SshConnector.open(connection, credentials, trusted)
        session = s
        try {
            val ch = s.openChannel("shell") as ChannelShell
            ch.setPtyType("xterm-256color")
            ch.setPtySize(cols, rows, 0, 0)
            input = ch.inputStream
            output = ch.outputStream
            ch.connect(RemoteClient.CONNECT_TIMEOUT_MS)
            channel = ch
        } catch (e: Exception) {
            close()
            throw RemoteException(RemoteErrors.map(e, connection.host), e)
        }
    }

    override fun read(buffer: ByteArray): Int = input?.read(buffer) ?: -1

    override fun write(bytes: ByteArray) {
        val out = output ?: return
        out.write(bytes)
        out.flush()
    }

    override fun resize(cols: Int, rows: Int) {
        channel?.setPtySize(cols, rows, 0, 0)
    }

    override fun close() {
        channel?.disconnect()
        session?.disconnect()
        channel = null
        session = null
        input = null
        output = null
    }
}
