package com.whatcode.remote

import java.io.Closeable

/**
 * Keeps one connection for the screens: it connects when first needed, lets one job at a time use it, and after a
 * dropped connection connects again. No Android here (unit tested).
 */
class RemoteSession(private val create: () -> RemoteClient) : Closeable {
    private var client: RemoteClient? = null

    /**
     * Runs [job] on a connected client. With [retry] a job that lost the connection is run once more on a new one;
     * that is only for jobs that are safe to repeat, such as listing and whole-file transfers that start again.
     */
    @Synchronized
    fun <T> run(retry: Boolean = false, job: (RemoteClient) -> T): T {
        val reused = client?.isConnected == true
        try {
            return job(connected())
        } catch (e: RemoteException) {
            if (!e.failure.canRetry) throw e
            drop()
            // A connection that was just made and failed would only fail again.
            if (!retry || !reused) throw e
            return job(connected())
        }
    }

    private fun connected(): RemoteClient {
        client?.let { if (it.isConnected) return it }
        drop()
        val fresh = create()
        fresh.connect()
        client = fresh
        return fresh
    }

    private fun drop() {
        client?.close()
        client = null
    }

    @Synchronized
    override fun close() = drop()
}
