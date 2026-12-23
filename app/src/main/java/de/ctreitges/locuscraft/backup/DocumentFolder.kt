package de.ctreitges.locuscraft.backup

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException

/**
 * Ordner aus der Android-Dateiauswahl (Storage Access Framework, „Ordner wählen“). Kennungen sind Dokument-URIs.
 */
// Context7: Android Intent.ACTION_OPEN_DOCUMENT_TREE / DocumentsContract — buildDocumentUriUsingTree mit
// getTreeDocumentId, createDocument, renameDocument (nur mit Document.FLAG_SUPPORTS_RENAME), deleteDocument;
// Name und Größe über OpenableColumns.
class DocumentFolder(private val resolver: ContentResolver, tree: Uri) : SaveFolder {
    private val dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    override fun create(name: String): String =
        DocumentsContract.createDocument(resolver, dir, MIME_PART, name)?.toString()
            ?: throw IOException("Datei nicht angelegt")

    override fun write(id: String, source: File) {
        val out = resolver.openOutputStream(Uri.parse(id), "wt") ?: throw IOException("nicht beschreibbar")
        out.use { o -> source.inputStream().use { it.copyTo(o) } }
    }

    override fun rename(id: String, name: String): String =
        DocumentsContract.renameDocument(resolver, Uri.parse(id), name)?.toString()
            ?: throw IOException("Umbenennen nicht möglich")

    override fun describe(id: String): Pair<String, Long?> {
        resolver.query(Uri.parse(id), arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0) to (if (c.isNull(1)) null else c.getLong(1))
        }
        throw IOException("Datei nicht gefunden")
    }

    override fun canRename(id: String): Boolean {
        resolver.query(Uri.parse(id), arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getInt(0) and DocumentsContract.Document.FLAG_SUPPORTS_RENAME != 0
        }
        return false
    }

    override fun hasContent(id: String): Boolean = resolver.openInputStream(Uri.parse(id))?.use { it.read() != -1 } ?: false

    override fun delete(id: String) {
        if (!DocumentsContract.deleteDocument(resolver, Uri.parse(id))) throw IOException("Datei nicht entfernt")
    }

    private companion object {
        /** Neutraler Typ für die Teil-Datei, damit der Anbieter keine eigene Endung anhängt. */
        const val MIME_PART = "application/octet-stream"
    }
}
