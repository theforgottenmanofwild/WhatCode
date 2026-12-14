package com.whatcode.settings.sync

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.whatcode.settings.SettingsBackup
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException

/**
 * The sync file as the system's file picker gave it: one file, or a folder in which [FILE_NAME] is looked for and made.
 * Works with any place the picker offers, such as a folder another app keeps in step between devices. Errors come out
 * as [IOException] with words for the person.
 *
 * A folder that only has the [OLD_NAME] of earlier versions is read from it. Once the zip is written there, the old
 * file says that it moved, so that a device with an earlier version reports a newer format instead of carrying on with
 * settings that no longer change.
 */
class SafTarget(context: Context, private val place: Place) : SyncTarget {

    private val resolver: ContentResolver = context.applicationContext.contentResolver
    private val uri: Uri = Uri.parse(place.uri)
    private val folder = place.kind == Place.Kind.FOLDER

    override fun read(): ByteArray? = guarded {
        val doc = if (folder) child(FILE_NAME) ?: child(OLD_NAME) ?: return@guarded null else uri
        val stream = try {
            resolver.openInputStream(doc)
        } catch (e: FileNotFoundException) {
            // In a folder the file was just listed, so it is there and must not be taken for missing and written over.
            throw IOException(if (folder) "The file in the folder could not be opened." else GONE)
        }
        if (stream == null) throw IOException("The file could not be opened.")
        stream.use { input ->
            val bytes = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            val limit = SettingsBackup.readLimit()
            while (true) {
                val n = input.read(chunk)
                if (n < 0) break
                if (bytes.size() + n > limit) throw IOException("The file is too big to be read on this device.")
                bytes.write(chunk, 0, n)
            }
            bytes.toByteArray()
        }
    }

    override fun write(bytes: ByteArray) {
        guarded {
            if (!folder) {
                put(uri, bytes)
                return@guarded
            }
            put(child(FILE_NAME) ?: make(), bytes)
            child(OLD_NAME)?.let { put(it, MOVED.toByteArray(Charsets.UTF_8)) }
        }
    }

    private fun put(doc: Uri, bytes: ByteArray) {
        val out = try {
            resolver.openOutputStream(doc, "wt")
        } catch (e: FileNotFoundException) {
            throw IOException(GONE)
        }
        if (out == null) throw IOException("The file could not be opened to be saved.")
        out.use { it.write(bytes) }
    }

    /** The file called [name] inside the folder, or null when there is none. */
    private fun child(name: String): Uri? {
        val parentId = DocumentsContract.getTreeDocumentId(uri)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(uri, parentId)
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        // No list is not an empty one: taking it so would make a second file beside the first.
        val list = resolver.query(children, columns, null, null, null) ?: throw IOException("The folder could not be read.")
        list.use { c ->
            while (c.moveToNext()) {
                if (c.getString(1) == name) return DocumentsContract.buildDocumentUriUsingTree(uri, c.getString(0))
            }
        }
        return null
    }

    private fun make(): Uri {
        val parent = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        return DocumentsContract.createDocument(resolver, parent, MIME, FILE_NAME)
            ?: throw IOException("The file could not be made in the folder.")
    }

    /** Turns what a provider throws into words the person can act on. */
    private fun <T> guarded(block: () -> T): T = try {
        block()
    } catch (e: SecurityException) {
        throw IOException("WhatCode no longer has access to this place. Choose it again.")
    } catch (e: IllegalArgumentException) {
        throw IOException("This place is not usable any more. Choose it again.")
    }

    companion object {
        /** The name of the file made inside a chosen folder. */
        const val FILE_NAME = "whatcode-settings.zip"
        const val MIME = "application/zip"
        private const val OLD_NAME = "whatcode-settings.json"
        private const val MOVED = """{ "app": "WhatCode", "format": 2, "moved": "whatcode-settings.zip" }"""
        private const val GONE = "The file is not there any more. Choose it again."
    }
}
