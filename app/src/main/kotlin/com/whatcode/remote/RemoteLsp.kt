package com.whatcode.remote

import com.whatcode.files.FolderAddress
import com.whatcode.files.FolderSource
import com.whatcode.lsp.Lsp
import com.whatcode.termuxfiles.TermuxDocument

/** How a file on a server is named to the language servers that run there, and back. No Android here (unit tested). */
object RemoteLsp {

    /** A file on a server as the editor tells the servers: the saved connection it is on and its `file:` address there. */
    class Place(val connectionId: String, val uri: String)

    /** Where the tab with [ref] is for the servers, or null when its text is not from a server. */
    fun placeOf(ref: TermuxDocument.Ref?): Place? =
        (ref as? RemoteDocument.Ref)?.let { Place(it.connectionId, Lsp.fileUri(it.path)) }

    /** The path of the open folder when it is on a server, else null. */
    fun folderOf(source: FolderSource?): String? = (source as? FolderSource.Remote)?.path

    /** The address that opens, in the editor, the file a server of [connectionId] named by [uri]; null for an address that is no path. */
    fun addressOf(connectionId: String, uri: String): String? = Lsp.pathOf(uri)?.let { FolderAddress.remote(connectionId, it) }
}
