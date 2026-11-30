package com.whatcode.terminal

import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The steps of saving a file through the file view: the data goes in pieces into a part file, and a last, empty piece
 * puts the part file in place of the real one. Until then the real file is untouched. No Android here (unit tested).
 */
object FsSave {

    /**
     * [write] sends one `write` request with the given fields and [abort] throws the part file away. [expect] is the
     * `modified` time the file should still have (0 for no check), and [token] names the part file.
     */
    fun run(
        write: (Map<String, Any?>) -> FsResult<FsReply>,
        abort: () -> Unit,
        data: ByteArray,
        expect: Long,
        token: String,
        cancelled: AtomicBoolean,
        pieceSize: Int = FsClient.PIECE.toInt(),
    ): FsResult<FsSaved> {
        fun stop(failure: FsFailure): FsResult.Failed {
            abort()
            return FsResult.Failed(failure)
        }

        var offset = 0
        while (offset < data.size) {
            if (cancelled.get()) return stop(FsFailure("cancelled", "Cancelled"))
            val length = minOf(pieceSize, data.size - offset)
            val piece = Base64.getEncoder().encodeToString(data.copyOfRange(offset, offset + length))
            val r = write(mapOf("data" to piece, "offset" to offset, "upload" to token))
            if (r is FsResult.Failed) return stop(r.failure)
            offset += length
        }
        if (cancelled.get()) return stop(FsFailure("cancelled", "Cancelled"))

        val last = mapOf("data" to "", "offset" to data.size, "upload" to token, "commit" to true, "expect" to expect)
        return when (val r = write(last)) {
            // When it is not known whether the commit happened, nothing more is asked of the server.
            is FsResult.Failed -> if (r.failure.code == "unsure") r else stop(r.failure)
            is FsResult.Ok -> {
                val saved = FsProtocol.saved(r.value)
                when {
                    saved == null -> FsResult.Failed(FsFailure("protocol", "Unreadable answer"))
                    saved.size != data.size.toLong() ->
                        FsResult.Failed(FsFailure("failed", "The saved file does not have the expected size."))
                    else -> FsResult.Ok(saved)
                }
            }
        }
    }
}
