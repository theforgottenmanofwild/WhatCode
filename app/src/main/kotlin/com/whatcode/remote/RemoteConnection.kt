package com.whatcode.remote

/**
 * One saved remote connection: where it is, how to log in and where to start. The password and the private key are
 * not part of it; they are kept apart, encrypted, and looked up by [id]. No Android here (unit tested).
 */
data class RemoteConnection(
    val id: String,
    val name: String,
    val protocol: Protocol,
    val host: String,
    val port: Int,
    val user: String,
    val auth: Auth = Auth.PASSWORD,
    /** The id of the saved key to use when [auth] is [Auth.KEY]; "" otherwise. */
    val keyId: String = "",
    val startFolder: String = "/",
    /** For FTPS only: the secure connection is started at once (implicit, usually port 990) instead of after hello (explicit). */
    val implicitTls: Boolean = false,
) {
    enum class Protocol(val label: String, val encrypted: Boolean) {
        FTP("FTP", false),
        FTPS("FTPS", true),
        SFTP("SFTP", true),
        SSH("SSH", true);

        /** True for the two that speak SSH, which use keys and a host key. */
        val usesSsh: Boolean get() = this == SFTP || this == SSH
    }

    enum class Auth { PASSWORD, KEY, ASK_EACH_TIME }

    /** One thing wrong with a connection, with the name of the field it belongs to. */
    data class Problem(val field: Field, val message: String)

    enum class Field { NAME, HOST, PORT, USER, KEY, START_FOLDER, AUTH }

    /** What is wrong with this connection, in the order the fields are shown; empty when it can be saved. */
    fun problems(): List<Problem> = validate(this)

    companion object {
        const val FTP_PORT = 21
        const val FTPS_IMPLICIT_PORT = 990
        const val SSH_PORT = 22

        /** The port that goes with [protocol]; for FTPS it depends on [implicitTls]. */
        fun defaultPort(protocol: Protocol, implicitTls: Boolean = false): Int = when (protocol) {
            Protocol.FTP -> FTP_PORT
            Protocol.FTPS -> if (implicitTls) FTPS_IMPLICIT_PORT else FTP_PORT
            Protocol.SFTP, Protocol.SSH -> SSH_PORT
        }

        /** True when [port] is one of the usual ports of some protocol, so that changing the protocol may change it too. */
        fun isUsualPort(port: Int): Boolean = port == FTP_PORT || port == FTPS_IMPLICIT_PORT || port == SSH_PORT

        fun validate(c: RemoteConnection): List<Problem> {
            val out = arrayListOf<Problem>()
            if (c.name.isBlank()) out.add(Problem(Field.NAME, "Give the connection a name."))
            val host = c.host.trim()
            if (host.isEmpty()) out.add(Problem(Field.HOST, "Type the address of the server."))
            else if (!validHost(host)) out.add(Problem(Field.HOST, "That is not a server name or an IP address."))
            if (c.port !in 1..65535) out.add(Problem(Field.PORT, "The port is a number from 1 to 65535."))
            if (c.user.isBlank() && c.protocol != Protocol.FTP) out.add(Problem(Field.USER, "Type the user name."))
            if (c.user.any { it.isISOControl() }) out.add(Problem(Field.USER, "The user name has a character that cannot be used."))
            if (c.auth == Auth.KEY) {
                if (!c.protocol.usesSsh) out.add(Problem(Field.AUTH, "A key can only be used with SFTP and SSH."))
                else if (c.keyId.isBlank()) out.add(Problem(Field.KEY, "Pick the key to use."))
            }
            if (!c.startFolder.startsWith("/") || c.startFolder.any { it == '\u0000' || it == '\n' || it == '\r' }) {
                out.add(Problem(Field.START_FOLDER, "The start folder begins with /, for example /home/me."))
            }
            if (c.implicitTls && c.protocol != Protocol.FTPS) out.add(Problem(Field.AUTH, "Implicit TLS belongs to FTPS only."))
            return out
        }

        /** A server name (letters, digits, dots, dashes), an IPv4 address, or an IPv6 address, with no scheme, path or spaces. */
        fun validHost(host: String): Boolean {
            if (host.isEmpty() || host.length > 253) return false
            if (':' in host) return host.all { it.isLetterOrDigit() && it.code < 128 || it == ':' || it == '.' || it == '%' } && host.count { it == ':' } >= 2
            if (host.startsWith(".") || host.endsWith(".") || host.startsWith("-") || ".." in host) return false
            return host.all { it.isLetterOrDigit() && it.code < 128 || it == '.' || it == '-' || it == '_' }
        }

        /** The warning shown when a connection that is not encrypted is saved; null for the others. */
        fun plainWarning(c: RemoteConnection): String? =
            if (c.protocol == Protocol.FTP) "Plain FTP is not encrypted: the password and the files can be read by anyone on the network. Use FTPS or SFTP if the server has them." else null

        /** A short line that says what a connection is, for the list: `SFTP user@host:22`. */
        fun summary(c: RemoteConnection): String {
            val host = if (':' in c.host) "[${c.host}]" else c.host
            val who = if (c.user.isBlank()) host else "${c.user}@$host"
            return "${c.protocol.label} $who:${c.port}"
        }
    }
}
