package de.ctreitges.locuscraft.io

import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException
import java.io.InputStream

/** Woher die Datei kommt: nur content://, Fehler fremder Anbieter enden als Lesefehler (T11, T12). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ImportSourceTest {
    @Test
    fun onlyContentUrisAreAccepted() {
        assertTrue(GeoFileReader.isAllowedScheme("content"))
        assertFalse(GeoFileReader.isAllowedScheme("file"))
        assertFalse(GeoFileReader.isAllowedScheme("http"))
        assertFalse(GeoFileReader.isAllowedScheme(null))
    }

    @Test
    fun sharedAndOpenedFilesAreFound() {
        val uri = Uri.parse("content://anbieter/datei.gpx")
        assertEquals(uri, ImportActivity.sourceUri(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uri)))
        assertEquals(uri, ImportActivity.sourceUri(Intent(Intent.ACTION_VIEW, uri)))
        assertEquals(null, ImportActivity.sourceUri(Intent(Intent.ACTION_SEND)))
    }

    @Test
    fun providerErrorBecomesReadFailed() {
        val failed = GeoRead.Failed(GeoError.READ_FAILED)
        assertEquals(failed, GeoFileReader.read { null })
        assertEquals(failed, GeoFileReader.read { throw SecurityException("Zugriff entzogen") })
        assertEquals(failed, GeoFileReader.read { throw IllegalStateException("Anbieter weg") })
        assertEquals(failed, GeoFileReader.read { throw IOException("weg") })
        // Gültiger Anfang, dann bricht die Verbindung ab (nicht „kaputt“, sondern „nicht lesbar“).
        val head = "<gpx xmlns=\"http://www.topografix.com/GPX/1/1\"><wpt lat=\"1\" lon=\"2\">".toByteArray()
        val breaksMidway = object : InputStream() {
            var n = 0
            override fun read(): Int = if (n < head.size) head[n++].toInt() else throw IOException("Verbindung weg")
        }
        assertEquals(failed, GeoFileReader.read { breaksMidway })
        val runtimeMidway = object : InputStream() {
            override fun read(): Int = throw IllegalStateException("Anbieter abgestürzt")
        }
        assertEquals(failed, GeoFileReader.read { runtimeMidway })
    }
}
