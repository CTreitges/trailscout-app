package de.ctreitges.locuscraft.io

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import de.ctreitges.locuscraft.library.LibraryDao
import de.ctreitges.locuscraft.library.PointEntity
import de.ctreitges.locuscraft.library.TrackEntity
import de.ctreitges.locuscraft.library.TrackPointEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.io.path.createTempDirectory

/**
 * Was geteilt wird: ein Track, ein Punkt (mit den Werten aus dem Punkt-Bildschirm, auch ungespeicherten) oder ein
 * ganzer Ordner (folderId null = „ohne Ordner“).
 */
sealed interface ExportTarget {
    data class Track(val trackId: Long) : ExportTarget
    data class Point(val point: PointEntity) : ExportTarget
    data class Folder(val folderId: Long?, val name: String) : ExportTarget

    /** Noch nicht gespeicherter Track, z. B. die geplante Route im Planer (Teilen ohne Speichern). */
    data class Draft(val track: TrackEntity, val points: List<TrackPointEntity>) : ExportTarget
}

/**
 * Export per „Teilen“: Datei in einen eigenen Unterordner von `cache/export/` schreiben (nur dieser Ordner ist per
 * FileProvider freigegeben, T14) und mit nur-lesender Freigabe an die gewählte App geben. Jeder Export bekommt einen
 * eigenen Unterordner, damit ein späterer Export keine Datei löscht, die eine Ziel-App noch lesen will; Exporte älter
 * als ein Tag werden beim nächsten Export aufgeräumt.
 */
// Context7: AndroidX FileProvider — getUriForFile, cache-path in res/xml, Intent.FLAG_GRANT_READ_URI_PERMISSION.
class GeoExporter(private val context: Context, private val lib: LibraryDao) {
    /** Liest die Daten und schreibt die Datei; null, wenn es das Objekt nicht mehr gibt. */
    suspend fun export(target: ExportTarget, format: GeoFormat): File? = withContext(Dispatchers.IO) {
        val (title, document) = when (target) {
            is ExportTarget.Track -> {
                val track = lib.track(target.trackId) ?: return@withContext null
                track.name to GeoLibrary.document(track.name, listOf(track to lib.trackPoints(track.id)), emptyList())
            }
            is ExportTarget.Point -> target.point.name to GeoLibrary.document(target.point.name, emptyList(), listOf(target.point))
            is ExportTarget.Folder -> {
                val tracks = lib.savedTracksIn(target.folderId).map { it to lib.trackPoints(it.id) }
                target.name to GeoLibrary.document(target.name, tracks, lib.pointsIn(target.folderId))
            }
            is ExportTarget.Draft ->
                target.track.name to GeoLibrary.document(target.track.name, listOf(target.track to target.points), emptyList())
        }
        writeFile(context.cacheDir, title, format, document)
    }

    /** Auswahl „Teilen mit …“ für die Datei. */
    fun shareIntent(file: File, format: GeoFormat, chooserTitle: String): Intent = shareIntent(file, format.mimeType, chooserTitle)

    /**
     * Auswahl „Teilen mit …“ für ein PNG (Track als Bild, F35). Die Auswahl erscheint auch, wenn nur eine App Bilder
     * annimmt (Container: nur „Drucken“ — Android sprang sonst direkt dorthin, wie früher beim Standort-Teilen).
     */
    // Context7: Android Intent-Referenz EXTRA_AUTO_LAUNCH_SINGLE_CHOICE (ACTION_CHOOSER, API 29).
    fun imageShareIntent(file: File, chooserTitle: String): Intent =
        shareIntent(file, "image/png", chooserTitle).putExtra(Intent.EXTRA_AUTO_LAUNCH_SINGLE_CHOICE, false)

    /** Auswahl „Teilen mit …“ für eine Datei aus [newShareDir] mit dem Typ [mimeType]. */
    fun shareIntent(file: File, mimeType: String, chooserTitle: String): Intent {
        val uri = FileProvider.getUriForFile(context, authority(context), file)
        fun send(withData: Boolean) = Intent(Intent.ACTION_SEND).apply {
            if (withData) setDataAndType(uri, mimeType) else type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newRawUri(file.name, uri) // damit die Leseerlaubnis auch über die Auswahl hinweg gilt
        }
        // Context7: Android Intent — EXTRA_ALTERNATE_INTENTS (weitere Varianten derselben Aktion, die Auswahl zeigt alle
        // passenden Ziele) und EXTRA_EXCLUDE_COMPONENTS (eigene Ziele ausblenden).
        // Hauptweg: Datei nur als EXTRA_STREAM (wie üblich, Mail/Messenger/Drive). Variante mit content:-URI in den Daten
        // für Apps wie Locus Map, die „Teilen“ nur so annehmen. Die eigene Import-Seite wäre als Ziel sinnlos.
        return Intent.createChooser(send(withData = false), chooserTitle)
            .putExtra(Intent.EXTRA_ALTERNATE_INTENTS, arrayOf(send(withData = true)))
            .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, ImportActivity::class.java)))
    }

    companion object {
        fun authority(context: Context) = "${context.packageName}.export"

        fun exportDir(cacheDir: File) = File(cacheDir, "export")

        private const val KEEP_MS = 24L * 60 * 60 * 1000

        /** Räumt Exporte älter als einen Tag auf und legt einen neuen, eigenen Unterordner von `cache/export/` an. */
        fun newShareDir(cacheDir: File, nowMillis: Long = System.currentTimeMillis()): File {
            val dir = exportDir(cacheDir).apply { mkdirs() }
            dir.listFiles()?.filter { nowMillis - it.lastModified() > KEEP_MS }?.forEach { it.deleteRecursively() }
            return createTempDirectory(dir.toPath(), "share-").toFile()
        }

        /** Räumt alte Exporte auf und schreibt die neue Datei unter einem sicheren Namen in einen neuen Unterordner. */
        fun writeFile(
            cacheDir: File,
            title: String,
            format: GeoFormat,
            document: GeoDocument,
            nowMillis: Long = System.currentTimeMillis(),
        ): File {
            val file = File(newShareDir(cacheDir, nowMillis), GeoLibrary.fileName(title, format))
            file.outputStream().use { GeoWriter.write(document, format, it) }
            return file
        }
    }
}
