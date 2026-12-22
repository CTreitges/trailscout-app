package de.ctreitges.locuscraft.io

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.core.content.FileProvider
import de.ctreitges.locuscraft.points.PhotoRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Fotos an Punkten (F25), nur im App-eigenen Speicher `files/point-photos/`. Jedes Foto wird beim Übernehmen neu als
 * JPEG geschrieben und auf [PhotoRules.MAX_EDGE] verkleinert: dabei fallen alle EXIF-Daten weg (Ort, Kamera, Zeit) —
 * beim späteren Teilen oder Sichern geht nichts davon ungewollt nach außen. Die Drehung aus EXIF wendet ImageDecoder
 * vorher an, das Bild steht also richtig herum.
 *
 * Kamera: die Kamera-App schreibt in `cache/camera/shot.jpg` (per FileProvider nur diese eine Datei freigegeben);
 * danach wird es wie ein Galeriefoto übernommen und die Rohdatei gelöscht. Es braucht keine Kamera-Berechtigung.
 */
// Context7: Android ImageDecoder — createSource(ContentResolver, Uri), decodeBitmap mit OnHeaderDecodedListener,
// setTargetSize nur in onHeaderDecoded; Activity Result TakePicture (Ziel-Uri per FileProvider) und PickVisualMedia.
class PointPhotos(private val context: Context) {
    private val shot: File get() = File(File(context.cacheDir, CAMERA_DIR).apply { mkdirs() }, "shot.jpg")

    /** Ziel für die Kamera-App (beschreibbar nur für diesen Aufruf). */
    fun cameraTarget(): Uri {
        shot.delete() // Rest eines abgebrochenen Fotos
        return FileProvider.getUriForFile(context, GeoExporter.authority(context), shot)
    }

    /** Foto der Kamera übernehmen; null = die Kamera hat nichts geschrieben. */
    suspend fun importCameraShot(): String? = withContext(Dispatchers.IO) {
        val file = shot
        if (!file.isFile || file.length() == 0L) return@withContext null
        try {
            store(ImageDecoder.createSource(file))
        } finally {
            file.delete()
        }
    }

    /** Foto aus der Galerie (bzw. Datei) übernehmen; [IOException] bei unlesbarem Bild. */
    suspend fun import(uri: Uri): String = withContext(Dispatchers.IO) {
        store(ImageDecoder.createSource(context.contentResolver, uri))
    }

    /**
     * Datei zu einem Namen aus der Datenbank; null bei fremd aussehenden Namen. Ohne Dateizugriff (läuft beim Zeichnen
     * jeder Bibliothekszeile, Review PR #33): ob es die Datei gibt, merkt erst das Laden im Hintergrund.
     */
    fun file(name: String?): File? = if (PhotoRules.isOwnName(name)) File(context.filesDir, "$DIR/$name") else null

    /** Foto löschen — nur eigene Dateien in `point-photos/`, alles andere wird nicht angefasst. */
    fun delete(name: String?) {
        file(name)?.delete()
    }

    /**
     * Verwaiste Fotos löschen (Review PR #33): alles in `point-photos/`, was nicht in [keep] steht — z. B. ein gewähltes
     * Foto, dessen Punkt-Bildschirm durch Wegwischen der App nie gespeichert oder abgebrochen wurde. Nur im IO-Thread.
     */
    fun keepOnly(keep: Set<String>): Int {
        val stale = File(context.filesDir, DIR).listFiles()?.filter { it.name !in keep } ?: return 0
        return stale.count { it.delete() }
    }

    private fun store(source: ImageDecoder.Source): String {
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val (w, h) = PhotoRules.targetSize(info.size.width, info.size.height)
            decoder.setTargetSize(w, h)
            // Software-Bitmap: compress() geht mit Hardware-Bitmaps nicht.
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val name = PhotoRules.newName()
        val dir = File(context.filesDir, DIR).apply { mkdirs() }
        val target = File(dir, name)
        val part = File(dir, "$name.part")
        try {
            part.outputStream().use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, PhotoRules.QUALITY, out)) throw IOException("JPEG")
            }
            if (!part.renameTo(target)) throw IOException("rename")
        } finally {
            part.delete()
            bitmap.recycle()
        }
        return name
    }

    companion object {
        const val DIR = "point-photos"
        const val CAMERA_DIR = "camera"
    }
}
