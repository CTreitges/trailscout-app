package de.ctreitges.locuscraft.io

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.points.PhotoRules
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Foto-Ablage (F25, Bedrohungsmodell): großes Kamerafoto mit Ort und Kamera in EXIF → App-eigener Ordner, verkleinert,
 * ohne EXIF; die Rohdatei der Kamera ist danach weg. Löschen trifft nur eigene Dateien.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
// Context7: Robolectric GraphicsMode — NATIVE dekodiert und kodiert Bilder echt (ImageDecoder, Bitmap.compress).
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PointPhotosTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val photos = PointPhotos(context)
    private val shot = File(context.cacheDir, "${PointPhotos.CAMERA_DIR}/shot.jpg")

    private fun cameraShot(width: Int, height: Int) {
        shot.parentFile!!.mkdirs()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(40, 120, 90)) }
        shot.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(shot.path).apply {
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "50/1,18/1,4428/100")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "6/1,56/1,4416/100")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E")
            setAttribute(ExifInterface.TAG_MAKE, "Testkamera")
            setAttribute(ExifInterface.TAG_DATETIME, "2026:12:02 14:30:00")
            saveAttributes()
        }
        // Gegenprobe: die Rohdatei trägt wirklich Ortsdaten
        assertTrue(hasLocation(shot))
    }

    private fun hasLocation(file: File) = ExifInterface(file.path).getLatLong(FloatArray(2))

    @Test
    fun cameraShotIsShrunkStoredPrivatelyAndWithoutExif() = runBlocking {
        cameraShot(4000, 3000)

        val name = photos.importCameraShot()

        assertTrue("$name", PhotoRules.isOwnName(name))
        val file = photos.file(name)!!
        assertEquals(File(context.filesDir, PointPhotos.DIR), file.parentFile)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        assertEquals(2048, bounds.outWidth)
        assertEquals(1536, bounds.outHeight)
        assertEquals("image/jpeg", bounds.outMimeType)
        val exif = ExifInterface(file.path)
        assertFalse("Ort aus EXIF darf nicht mitkommen", hasLocation(file))
        assertNull(exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
        assertNull(exif.getAttribute(ExifInterface.TAG_MAKE))
        assertNull(exif.getAttribute(ExifInterface.TAG_DATETIME))
        assertFalse("Rohdatei der Kamera bleibt nicht liegen", shot.exists())
        assertEquals(listOf(name), File(context.filesDir, PointPhotos.DIR).list()!!.toList())
    }

    @Test
    fun cancelledCameraGivesNoPhoto() = runBlocking {
        shot.delete()
        assertNull(photos.importCameraShot())
    }

    @Test
    fun deleteRemovesOnlyOwnFiles() = runBlocking {
        cameraShot(800, 600)
        val name = photos.importCameraShot()!!
        val decoy = File(context.filesDir, "decoy.jpg").apply { writeText("x") }

        photos.delete("../decoy.jpg")
        photos.delete("decoy.jpg")
        photos.delete(null)
        assertTrue(decoy.exists())
        assertNull(photos.file("../decoy.jpg"))

        photos.delete(name)
        assertFalse(photos.file(name)!!.exists())
        assertTrue(decoy.exists())
    }

    /** Review PR #33: nie gespeicherte Fotos (App weggewischt) räumt der Start weg, verwendete bleiben. */
    @Test
    fun keepOnlyRemovesOrphansInPhotoFolderOnly() = runBlocking {
        cameraShot(400, 300)
        val used = photos.importCameraShot()!!
        cameraShot(400, 300)
        val orphan = photos.importCameraShot()!!
        val decoy = File(context.filesDir, "decoy.jpg").apply { writeText("x") }

        assertEquals(1, photos.keepOnly(setOf(used)))

        assertTrue(photos.file(used)!!.exists())
        assertFalse(photos.file(orphan)!!.exists())
        assertTrue(decoy.exists())
    }
}
