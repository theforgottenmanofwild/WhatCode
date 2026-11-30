package com.whatcode.remote

/** What came of trying a connection. */
sealed class CheckResult {
    /** It worked; [summary] says what is in the start folder. */
    class Connected(val summary: String) : CheckResult()

    /** The server is new: show [identity] and ask. [ssh] is true for a host key and false for a certificate. */
    class NeedsTrust(val identity: ServerIdentity, val ssh: Boolean) : CheckResult()

    class Failed(val failure: RemoteFailure) : CheckResult()
}

/**
 * Tries a connection the way it will really be used: logs in and lists the start folder, then hangs up. It blocks, so
 * it is called off the main thread. Nothing is saved here. No Android here (unit tested).
 */
class RemoteCheck(
    private val store: RemoteStore,
    private val create: (RemoteConnection, Credentials, String?) -> RemoteClient = RemoteClient.Companion::create,
) {

    /**
     * [typedPassword] is a password just typed (not saved yet, or asked for each time). [trusted] is the identity that is
     * already trusted for this connection; by default what is saved for it.
     */
    fun run(connection: RemoteConnection, typedPassword: String? = null, trusted: String? = store.trusted(connection.id)): CheckResult {
        val credentials = try {
            store.credentials(connection, typedPassword)
        } catch (e: RemoteException) {
            return CheckResult.Failed(e.failure)
        }
        val client = create(connection, credentials, trusted)
        try {
            client.connect()
            val items = client.list(connection.startFolder)
            val folders = items.count { it.isFolder }
            return CheckResult.Connected("Connected. ${connection.startFolder} has ${plural(folders, "folder")} and ${plural(items.size - folders, "file")}.")
        } catch (e: UntrustedServer) {
            return CheckResult.NeedsTrust(e.identity, connection.protocol.usesSsh)
        } catch (e: RemoteException) {
            return CheckResult.Failed(e.failure)
        } catch (e: Exception) {
            return CheckResult.Failed(RemoteErrors.map(e, connection.host))
        } finally {
            try { client.close() } catch (_: Exception) {}
        }
    }

    private fun plural(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"
}
