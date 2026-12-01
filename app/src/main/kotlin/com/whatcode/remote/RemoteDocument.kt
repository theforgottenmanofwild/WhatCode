package com.whatcode.remote

import com.whatcode.files.TextEncoding
import com.whatcode.termuxfiles.TermuxDocument
import com.whatcode.terminal.FsFileBytes

/**
 * How a file read from a server becomes text for a tab and goes back as bytes. No Android here (unit tested). The rule
 * is the one for Termux files: a file is only offered for editing when saving it again would write back exactly what
 * was read.
 */
object RemoteDocument {

    /** The biggest file read into a tab; bigger ones are downloaded instead. */
    const val MAX_EDIT_BYTES = 8L * 1024 * 1024

    /**
     * Where a tab's text came from: [path] on the connection [connectionId], which was [size] bytes and last changed at
     * [modified] when it was read or last saved. It is a Termux reference too, so a tab carries it the same way.
     */
    class Ref(path: String, modified: Long, val connectionId: String, val size: Long) : TermuxDocument.Ref(path, modified)

    fun open(data: ByteArray, size: Long, complete: Boolean = true): TermuxDocument.Opened =
        TermuxDocument.open(FsFileBytes(data, size, complete, 0))

    fun encode(text: String, spec: TextEncoding.Spec): ByteArray? = TermuxDocument.encode(text, spec)

    fun nameOf(path: String): String = TermuxDocument.nameOf(path)

    /** True when the file on the server is not as it was when the tab got it, so a save needs a yes. */
    fun changedSince(ref: Ref, now: RemoteEntry?): Boolean =
        RemoteJobs.changedSince(RemoteEntry(nameOf(ref.path), ref.path, false, ref.size, ref.modified), now)

    /** The reference after a save of [bytes] that left the file with the answer [now] (null when the server did not say). */
    fun afterSave(ref: Ref, bytes: Int, now: RemoteEntry?): Ref =
        Ref(ref.path, now?.modified ?: ref.modified, ref.connectionId, now?.size ?: bytes.toLong())

    /** Why a file is not read into a tab, or null when it can be. */
    fun tooBig(size: Long): String? =
        if (size > MAX_EDIT_BYTES) "This file is too big to edit here (${size / 1024 / 1024} MB). Download it instead." else null
}
